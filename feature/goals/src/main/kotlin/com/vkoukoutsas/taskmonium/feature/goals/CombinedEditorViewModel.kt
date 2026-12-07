package com.vkoukoutsas.taskmonium.feature.goals

import android.content.res.Resources
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.domain.ObserveRuleProgressUseCase
import com.vkoukoutsas.taskmonium.core.domain.RuleTargetInfo
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProblem
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.combinedPartProblems
import com.vkoukoutsas.taskmonium.core.ui.combinedGoalText
import com.vkoukoutsas.taskmonium.core.ui.combinedPartText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import javax.inject.Inject

/** CMB-05: what the combined editor is changing. [partUids] are the chosen goals, first = "Either", second = "or". */
data class CombinedForm(
    val partUids: List<String> = emptyList(),
    val period: RulePeriod = RulePeriod.Daily,
    val days: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    val name: String = "",
    val enabled: Boolean = true,
    /** CMB-07: either part met on this many days or weeks of [period]; null = once over the whole period. */
    val repeat: RuleRepeat? = null,
)

/** A goal that can be a part: its rule and target info. */
data class PartChoice(val rule: UsageRule, val target: RuleTargetInfo)

sealed interface CombinedEditorUiState {
    data object Loading : CombinedEditorUiState

    data object NotFound : CombinedEditorUiState

    data class Editing(
        val form: CombinedForm,
        val isNew: Boolean,
        /** Goals that can be parts: "at least" goals of any area (C2), not combined, valid on their own. */
        val choices: List<PartChoice>,
        val problems: Set<RuleProblem>,
        val showProblems: Boolean,
        val isDirty: Boolean = false,
        val isArchived: Boolean = false,
        /** CMB-03: one of its goals was deleted, so it was paused with the other one. */
        val lostPart: Boolean = false,
        /** REV-25: a third goal was tapped while two are chosen; nothing changed, the screen says why. */
        val partsFullHint: Boolean = false,
    ) : CombinedEditorUiState {
        val chosen: List<PartChoice> get() = form.partUids.mapNotNull { uid ->
            choices.firstOrNull { it.rule.uid == uid }
        }

        /** "Either 5,000 steps or a ride today", once two goals are chosen. */
        fun preview(res: Resources): String? =
            chosen.takeIf { it.size >= RuleTarget.Combined.MIN_PARTS }?.let { parts ->
                res.getString(
                    R.string.goals_combined_preview,
                    combinedGoalText(res, parts.map { combinedPartText(res, it.rule, it.target.name) }, form.period),
                )
            }
    }
}

sealed interface CombinedEditorEvent {
    /** Chooses a goal as the next part, or un-chooses it. At most two. */
    data class TogglePart(val uid: String) : CombinedEditorEvent
    data class SetName(val name: String) : CombinedEditorEvent
    data class SetEnabled(val enabled: Boolean) : CombinedEditorEvent

    /** Period and weekdays, from the shared sections ([RuleEditorEvent.SetPeriod], ToggleDay, SetDays). */
    data class Schedule(val event: RuleEditorEvent) : CombinedEditorEvent
    data object Save : CombinedEditorEvent
    data object Delete : CombinedEditorEvent
    data object Archive : CombinedEditorEvent
}

/**
 * CMB-03 / CMB-05: create or edit a combined goal ("Combine two goals"). Parts are existing goals, linked live (C3).
 * Validation is the model's and the repository's own ([UsageRule.problems], [combinedPartProblems]).
 */
@HiltViewModel
class CombinedEditorViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val ruleRepository: UsageRuleRepository,
    appRepository: AppRepository,
    categoryRepository: CategoryRepository,
    private val timeSource: TimeSource,
) : ViewModel() {
    private val ruleId: Long = savedStateHandle.get<Long>(KEY_RULE) ?: 0L
    private var original: UsageRule? = null
    private var openedForm: CombinedForm? = null
    private val form = MutableStateFlow<CombinedForm?>(null)
    private val showProblems = MutableStateFlow(false)
    private val notFound = MutableStateFlow(false)
    private val partsFullHint = MutableStateFlow(false)
    private val _closed = Channel<Int>(Channel.CONFLATED)

    /** Emits a string resource id once saved, archived or deleted (UX-31). */
    val closed = _closed.receiveAsFlow()

    init {
        viewModelScope.launch {
            if (ruleId > 0) {
                val rule = ruleRepository.observeRule(ruleId).first()
                val target = rule?.target as? RuleTarget.Combined
                if (rule == null || target == null) {
                    notFound.value = true
                    return@launch
                }
                original = rule
                form.value = CombinedForm(
                    partUids = target.partUids,
                    period = rule.period,
                    days = rule.activeDays,
                    name = rule.targetLabel.orEmpty(),
                    enabled = rule.enabled,
                    repeat = rule.repeat,
                )
            } else {
                form.value = CombinedForm()
            }
            openedForm = form.value
            // REV-25: the form as it was before the process died, when there is one.
            savedStateHandle.get<String>(FormDraft.KEY_COMBINED_DRAFT)?.let(FormDraft::decodeCombinedForm)
                ?.let { form.value = it }
        }
        viewModelScope.launch {
            form.collect { current ->
                val opened = openedForm
                if (current != null && opened != null) {
                    if (current != opened) {
                        savedStateHandle[FormDraft.KEY_COMBINED_DRAFT] = FormDraft.encode(current)
                    } else {
                        savedStateHandle.remove<String>(FormDraft.KEY_COMBINED_DRAFT) // edited back to what was saved
                    }
                }
            }
        }
    }

    private val choices = combine(
        ruleRepository.observeRules(),
        appRepository.observeApps(),
        categoryRepository.observeCategories(),
    ) { rules, apps, categories ->
        val appsByPackage = apps.associateBy { it.packageName }
        val categoriesById = categories.associateBy { it.id }
        rules.filter { isChoosable(it) }.map { rule ->
            PartChoice(rule, ObserveRuleProgressUseCase.describe(rule, appsByPackage, categoriesById))
        }
    }

    val uiState: StateFlow<CombinedEditorUiState> =
        combine(form, choices, showProblems, notFound, partsFullHint) { current, options, show, missing, full ->
            when {
                missing -> CombinedEditorUiState.NotFound

                current == null -> CombinedEditorUiState.Loading

                else -> CombinedEditorUiState.Editing(
                    form = current,
                    isNew = ruleId == 0L,
                    choices = options,
                    problems = problems(current, options.map { it.rule }),
                    showProblems = show,
                    isDirty = openedForm != null && current != openedForm,
                    isArchived = original?.isArchived == true,
                    lostPart = original?.let { (it.target as? RuleTarget.Combined)?.partUids?.size } == 1,
                    partsFullHint = full,
                )
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CombinedEditorUiState.Loading)

    fun onEvent(event: CombinedEditorEvent) {
        when (event) {
            is CombinedEditorEvent.TogglePart -> {
                // REV-25: a third goal is not silently swapped in for the first; say why nothing happened.
                val blocked = form.value?.let { it.isFull && event.uid !in it.partUids } == true
                partsFullHint.value = blocked
                if (!blocked) edit { it.toggling(event.uid) }
            }

            is CombinedEditorEvent.SetName -> edit { it.copy(name = event.name.take(UsageRule.MAX_NAME_LENGTH)) }

            is CombinedEditorEvent.SetEnabled -> edit { it.copy(enabled = event.enabled) }

            is CombinedEditorEvent.Schedule -> edit { it.scheduling(event.event) }

            CombinedEditorEvent.Save -> save()

            CombinedEditorEvent.Delete -> close(R.string.goals_msg_deleted) { ruleRepository.deleteRule(ruleId) }

            CombinedEditorEvent.Archive -> close(R.string.goals_msg_archived) {
                ruleRepository.setArchived(ruleId, timeSource.nowMillis())
            }
        }
    }

    private fun edit(block: (CombinedForm) -> CombinedForm) = form.update { it?.let(block) }

    private fun close(messageRes: Int, action: suspend () -> Unit) {
        viewModelScope.launch {
            if (ruleId > 0) action()
            _closed.send(messageRes)
        }
    }

    private fun save() {
        val current = form.value ?: return
        viewModelScope.launch {
            val rules = ruleRepository.observeRules().first()
            if (problems(current, rules).isNotEmpty()) {
                showProblems.value = true
                return@launch
            }
            ruleRepository.saveRule(rule(current))
            _closed.send(R.string.goals_msg_saved)
        }
    }

    private fun problems(form: CombinedForm, rules: List<UsageRule>): Set<RuleProblem> {
        val byUid = rules.associateBy { it.uid }
        return rule(form).problems() + combinedPartProblems(form.partUids.map { byUid[it] })
    }

    private fun rule(form: CombinedForm) = UsageRule(
        id = original?.id ?: 0,
        target = RuleTarget.Combined(form.partUids),
        type = RuleType.MIN_GOAL,
        amount = UsageRule.COMBINED_AMOUNT,
        activeDays = form.days,
        // One part left (CMB-03): stays a draft until a second one is chosen.
        enabled = form.enabled,
        uid = original?.uid.orEmpty(),
        targetLabel = form.name.trim().takeIf { it.isNotEmpty() },
        period = form.period,
        archivedAt = original?.archivedAt,
        repeat = form.repeat,
        createdAt = original?.createdAt,
    )

    internal companion object {
        const val KEY_RULE = "ruleId"

        /** "At least" goals of any area that are valid on their own, not archived and not combined (C2). */
        fun isChoosable(rule: UsageRule): Boolean = rule.target !is RuleTarget.Combined &&
            rule.target != RuleTarget.NoTarget &&
            rule.type == RuleType.MIN_GOAL &&
            !rule.partOnly &&
            !rule.isArchived &&
            rule.problems().isEmpty()
    }
}

/** Two goals are chosen: another one can only be added after one is un-chosen. */
internal val CombinedForm.isFull: Boolean get() = partUids.size >= RuleTarget.Combined.MAX_PARTS

/** At most two parts; a chosen goal is removed again on a second tap, and a third one is refused (REV-25). */
internal fun CombinedForm.toggling(uid: String): CombinedForm = when {
    uid in partUids -> copy(partUids = partUids - uid)
    isFull -> this
    else -> copy(partUids = partUids + uid)
}

/** Period, weekdays and repeat count (CMB-07) from the shared editor sections. */
internal fun CombinedForm.scheduling(event: RuleEditorEvent): CombinedForm = when (event) {
    is RuleEditorEvent.SetPeriod -> copy(
        period = event.period,
        repeat = repeat?.let { fitRepeat(it.unit, it.count, event.period, days) },
    )

    is RuleEditorEvent.SetRepeat -> copy(repeat = event.unit?.let { fitRepeat(it, event.count, period, days) })

    is RuleEditorEvent.ToggleDay -> withDays(if (event.day in days) days - event.day else days + event.day)

    is RuleEditorEvent.SetDays -> withDays(event.days)

    else -> this
}

private fun CombinedForm.withDays(newDays: Set<DayOfWeek>): CombinedForm =
    copy(days = newDays, repeat = repeat?.let { fitRepeat(it.unit, it.count, period, newDays) ?: it })
