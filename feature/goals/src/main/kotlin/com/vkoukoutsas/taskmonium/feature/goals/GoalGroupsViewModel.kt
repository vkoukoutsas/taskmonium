package com.vkoukoutsas.taskmonium.feature.goals

import android.content.res.Resources
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.GoalGroupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.domain.EarnAchievementsUseCase
import com.vkoukoutsas.taskmonium.core.model.GoalGroup
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** ACH-07: a goal that can be put in a group. */
data class GoalChoice(val uid: String, val name: String)

/** ACH-07: a group being made or changed. */
data class GroupDraft(
    val uid: String = "",
    val name: String = "",
    val ruleUids: Set<String> = emptySet(),
    val createdAtMs: Long = 0,
) {
    val canSave: Boolean get() = name.isNotBlank()
}

sealed interface GoalGroupsUiState {
    data object Loading : GoalGroupsUiState

    data class Success(
        val groups: List<GoalGroup>,
        /** Goals by uid, in the order offered. */
        val goals: List<GoalChoice>,
        val draft: GroupDraft? = null,
        val confirmDelete: GoalGroup? = null,
    ) : GoalGroupsUiState {
        private val names = goals.associate { it.uid to it.name }

        /** "Walk, Read and 2 more"; goals no longer offered (archived) are left out. */
        fun membersText(res: Resources, group: GoalGroup): String {
            val shown = group.ruleUids.mapNotNull { names[it] }.sorted()
            return when {
                shown.isEmpty() -> res.getString(R.string.goals_groups_no_goals)

                shown.size <= SHOWN -> shown.joinToString(", ")

                else -> res.getString(
                    R.string.goals_groups_members_more,
                    shown.take(SHOWN).joinToString(", "),
                    shown.size - SHOWN,
                )
            }
        }
    }

    private companion object {
        const val SHOWN = 3
    }
}

sealed interface GoalGroupsEvent {
    data object New : GoalGroupsEvent

    data class Edit(val uid: String) : GoalGroupsEvent

    data class SetName(val name: String) : GoalGroupsEvent

    data class Toggle(val ruleUid: String) : GoalGroupsEvent

    data object Save : GoalGroupsEvent

    data object Cancel : GoalGroupsEvent

    data class RequestDelete(val uid: String) : GoalGroupsEvent

    data object DismissDelete : GoalGroupsEvent

    data class Delete(val uid: String) : GoalGroupsEvent
}

/** ACH-07: Goals ⋮ › Goal groups. */
@HiltViewModel
class GoalGroupsViewModel @Inject constructor(
    private val groups: GoalGroupRepository,
    rules: UsageRuleRepository,
    apps: AppRepository,
    categories: CategoryRepository,
    private val timeSource: TimeSource,
) : ViewModel() {
    private val draft = MutableStateFlow<GroupDraft?>(null)
    private val confirmDeleteUid = MutableStateFlow<String?>(null)

    private val goals = combine(rules.observeRules(), apps.observeApps(), categories.observeCategories()) {
            ruleList,
            appList,
            categoryList,
        ->
        val active = ruleList.filterNot { it.isArchived }
        val names = EarnAchievementsUseCase.names(
            active,
            appList.map { it.packageName }.toSet(),
            categoryList.associate { it.id to it.name },
        )
        active.mapNotNull { rule -> names[rule.uid]?.let { GoalChoice(rule.uid, it) } }
    }

    val uiState: StateFlow<GoalGroupsUiState> =
        combine(groups.observeGroups(), goals, draft, confirmDeleteUid) { list, choices, open, deleteUid ->
            val sorted = list.sortedBy { it.name.lowercase() }
            val pendingDelete = deleteUid?.let { uid -> sorted.firstOrNull { it.uid == uid } }
            GoalGroupsUiState.Success(sorted, choices, open, pendingDelete)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GoalGroupsUiState.Loading)

    fun onEvent(event: GoalGroupsEvent) {
        when (event) {
            GoalGroupsEvent.New -> {
                confirmDeleteUid.value = null
                draft.value = GroupDraft()
            }

            is GoalGroupsEvent.Edit -> {
                confirmDeleteUid.value = null
                edit(event.uid)
            }

            is GoalGroupsEvent.SetName ->
                draft.value = draft.value?.copy(name = event.name.take(GoalGroup.MAX_NAME_LENGTH))

            is GoalGroupsEvent.Toggle -> draft.value = draft.value?.let { open ->
                val member = event.ruleUid in open.ruleUids
                open.copy(ruleUids = if (member) open.ruleUids - event.ruleUid else open.ruleUids + event.ruleUid)
            }

            GoalGroupsEvent.Save -> save()

            GoalGroupsEvent.Cancel -> {
                confirmDeleteUid.value = null
                draft.value = null
            }

            is GoalGroupsEvent.RequestDelete -> confirmDeleteUid.value = event.uid

            GoalGroupsEvent.DismissDelete -> confirmDeleteUid.value = null

            is GoalGroupsEvent.Delete -> {
                confirmDeleteUid.value = null
                draft.value = null
                viewModelScope.launch { groups.delete(event.uid) }
            }
        }
    }

    private fun edit(uid: String) {
        val group = (uiState.value as? GoalGroupsUiState.Success)?.groups?.firstOrNull { it.uid == uid } ?: return
        draft.value = GroupDraft(group.uid, group.name, group.ruleUids, group.createdAtMs)
    }

    private fun save() {
        val open = draft.value?.takeIf { it.canSave } ?: return
        val trimmedName = open.name.trim()
        confirmDeleteUid.value = null
        draft.value = null
        viewModelScope.launch {
            val group = GoalGroup(open.uid, trimmedName, ruleUids = open.ruleUids, createdAtMs = open.createdAtMs)
            groups.save(group, timeSource.nowMillis())
        }
    }
}
