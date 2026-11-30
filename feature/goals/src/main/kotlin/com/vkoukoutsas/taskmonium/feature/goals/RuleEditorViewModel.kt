package com.vkoukoutsas.taskmonium.feature.goals

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.domain.ObserveRuleProgressUseCase
import com.vkoukoutsas.taskmonium.core.domain.RuleTargetInfo
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProblem
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsageRule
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

/** What the editor is changing. [target] = null: nothing chosen yet. */
data class RuleForm(
    val target: RuleTarget?,
    val type: RuleType = RuleType.LIMIT,
    val minutes: Int = DEFAULT_MINUTES,
    val days: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    val enabled: Boolean = true,
    val period: RulePeriod = RulePeriod.Daily,
) {
    companion object {
        const val DEFAULT_MINUTES = 60
    }
}

/** Which kind of target the "What" chips show. */
enum class TargetKind { APP, CATEGORY, TOTAL }

sealed interface RuleEditorUiState {
    data object Loading : RuleEditorUiState

    /** The rule was deleted meanwhile. */
    data object NotFound : RuleEditorUiState

    data class Editing(
        val form: RuleForm,
        val isNew: Boolean,
        /** Apps that can be targeted (not hidden), by name. */
        val apps: List<TrackedApp>,
        val categories: List<Category>,
        /** Name, icon or color of the chosen target. */
        val target: RuleTargetInfo?,
        /** Name of the deleted category of a CAT-07 draft. */
        val draftLabel: String?,
        val problems: Set<RuleProblem>,
        /** Problems are shown after a first save attempt. */
        val showProblems: Boolean,
        /** The kind picked with the chips, before a concrete app or category is chosen. */
        val kind: TargetKind?,
    ) : RuleEditorUiState
}

sealed interface RuleEditorEvent {
    data class SelectKind(val kind: TargetKind) : RuleEditorEvent
    data class SelectApp(val packageName: String) : RuleEditorEvent
    data class SelectCategory(val categoryId: Long) : RuleEditorEvent
    data class SetType(val type: RuleType) : RuleEditorEvent
    data class SetMinutes(val minutes: Int) : RuleEditorEvent
    data class ToggleDay(val day: DayOfWeek) : RuleEditorEvent
    data class SetDays(val days: Set<DayOfWeek>) : RuleEditorEvent
    data class SetEnabled(val enabled: Boolean) : RuleEditorEvent

    /** Every day, each week, each month or custom dates; the amount is for the whole period. */
    data class SetPeriod(val period: RulePeriod) : RuleEditorEvent
    data object Save : RuleEditorEvent
    data object Delete : RuleEditorEvent
}

/**
 * GOAL-02: create or edit an app, category or total rule. Opened empty, for a rule ([KEY_RULE] > 0), or prefilled with
 * an app (DET-04, [KEY_PACKAGE]) or a category ([KEY_CATEGORY]). Validation is the model's own (1–1440 min, ≥ 1 day,
 * an enabled rule needs a target), so editor and repository agree.
 */
@HiltViewModel
class RuleEditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val ruleRepository: UsageRuleRepository,
    appRepository: AppRepository,
    categoryRepository: CategoryRepository,
) : ViewModel() {

    private val ruleId: Long = savedStateHandle.get<Long>(KEY_RULE) ?: 0L
    private val presetPackage: String? = savedStateHandle.get<String>(KEY_PACKAGE)
    private val presetCategory: Long = savedStateHandle.get<Long>(KEY_CATEGORY) ?: 0L

    private var original: UsageRule? = null
    private val form = MutableStateFlow<RuleForm?>(null)
    private val kind = MutableStateFlow<TargetKind?>(null)
    private val showProblems = MutableStateFlow(false)
    private val notFound = MutableStateFlow(false)

    private val _closed = Channel<Unit>(Channel.CONFLATED)

    /** Emits once the rule was saved or deleted: the screen closes. */
    val closed = _closed.receiveAsFlow()

    init {
        viewModelScope.launch {
            if (ruleId > 0) {
                val rule = ruleRepository.observeRule(ruleId).first()
                if (rule == null) {
                    notFound.value = true
                    return@launch
                }
                original = rule
                form.value = RuleForm(
                    rule.target,
                    rule.type,
                    rule.amount,
                    rule.activeDays,
                    rule.enabled,
                    rule.period,
                )
                kind.value = rule.target.kind()
            } else {
                val target = presetPackage?.let(RuleTarget::App)
                    ?: presetCategory.takeIf { it > 0 }?.let(RuleTarget::CategoryTarget)
                form.value = RuleForm(target)
                kind.value = target?.kind()
            }
        }
    }

    private val lists = combine(appRepository.observeApps(), categoryRepository.observeCategories()) { apps, cats ->
        apps.filterNot { it.isExcluded }.sortedBy { it.label.lowercase() } to cats
    }

    val uiState: StateFlow<RuleEditorUiState> = combine(form, kind, showProblems, notFound, lists) {
            current,
            currentKind,
            show,
            missing,
            (apps, categories),
        ->
        when {
            missing -> RuleEditorUiState.NotFound

            current == null -> RuleEditorUiState.Loading

            else -> RuleEditorUiState.Editing(
                form = current,
                isNew = ruleId == 0L,
                apps = apps,
                categories = categories,
                target = describeTarget(current, apps, categories),
                draftLabel = original?.takeIf { it.target == RuleTarget.NoTarget }?.targetLabel,
                problems = problems(current),
                showProblems = show,
                kind = currentKind,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RuleEditorUiState.Loading)

    fun onEvent(event: RuleEditorEvent) {
        when (event) {
            is RuleEditorEvent.SelectKind -> selectKind(event.kind)
            RuleEditorEvent.Save -> save()
            RuleEditorEvent.Delete -> delete()
            else -> edit { it.applying(event) }
        }
    }

    /** Plain form edits: target, type, amount, period, days, on/off. */
    private fun RuleForm.applying(event: RuleEditorEvent): RuleForm = when (event) {
        is RuleEditorEvent.SelectApp -> copy(target = RuleTarget.App(event.packageName))

        is RuleEditorEvent.SelectCategory -> copy(target = RuleTarget.CategoryTarget(event.categoryId))

        is RuleEditorEvent.SetType -> copy(type = event.type)

        is RuleEditorEvent.SetMinutes -> copy(
            minutes = event.minutes.coerceIn(UsageRule.MIN_MINUTES, maxMinutes(period)),
        )

        is RuleEditorEvent.SetPeriod -> copy(
            period = event.period,
            minutes = minutes.coerceAtMost(maxMinutes(event.period)),
        )

        is RuleEditorEvent.ToggleDay -> copy(days = if (event.day in days) days - event.day else days + event.day)

        is RuleEditorEvent.SetDays -> copy(days = event.days)

        is RuleEditorEvent.SetEnabled -> copy(enabled = event.enabled)

        else -> this
    }

    /** Total needs no further choice; switching between app and category clears the other kind's target. */
    private fun selectKind(selected: TargetKind) {
        kind.value = selected
        edit {
            when {
                selected == TargetKind.TOTAL -> it.copy(target = RuleTarget.TotalScreenTime)
                it.target?.kind() == selected -> it
                else -> it.copy(target = null)
            }
        }
    }

    private fun delete() {
        viewModelScope.launch {
            if (ruleId > 0) ruleRepository.deleteRule(ruleId)
            _closed.send(Unit)
        }
    }

    private fun edit(block: (RuleForm) -> RuleForm) = form.update { it?.let(block) }

    private fun save() {
        val current = form.value ?: return
        if (problems(current).isNotEmpty()) {
            showProblems.value = true
            return
        }
        viewModelScope.launch {
            // The target's current name is kept as label: shown if the app is uninstalled or the category deleted.
            val (apps, categories) = lists.first()
            val label = describeTarget(current, apps, categories)?.name ?: original?.targetLabel
            ruleRepository.saveRule(rule(current, current.target ?: RuleTarget.NoTarget).copy(targetLabel = label))
            _closed.send(Unit)
        }
    }

    private fun describeTarget(form: RuleForm, apps: List<TrackedApp>, categories: List<Category>): RuleTargetInfo? =
        form.target?.takeUnless { it == RuleTarget.NoTarget }?.let { target ->
            ObserveRuleProgressUseCase.describe(
                rule(form, target),
                apps.associateBy { it.packageName },
                categories.associateBy { it.id },
            )
        }

    /** The model's checks, plus "choose a target" while none is chosen. */
    private fun problems(form: RuleForm): Set<RuleProblem> {
        val target = form.target ?: return rule(form, RuleTarget.NoTarget).copy(enabled = true).problems()
        return rule(form, target).problems()
    }

    private fun maxMinutes(period: RulePeriod) = UsageRule.MAX_MINUTES * period.maxDays

    private fun rule(form: RuleForm, target: RuleTarget) = UsageRule(
        id = original?.id ?: 0,
        target = target,
        type = form.type,
        amount = form.minutes,
        activeDays = form.days,
        enabled = form.enabled,
        uid = original?.uid.orEmpty(),
        targetLabel = original?.targetLabel,
        period = form.period,
    )

    private fun RuleTarget.kind(): TargetKind? = when (this) {
        is RuleTarget.App -> TargetKind.APP
        is RuleTarget.CategoryTarget -> TargetKind.CATEGORY
        RuleTarget.TotalScreenTime -> TargetKind.TOTAL
        RuleTarget.NoTarget -> TargetKind.CATEGORY
        is RuleTarget.Fitness -> null
    }

    internal companion object {
        const val KEY_RULE = "ruleId"
        const val KEY_PACKAGE = "packageName"
        const val KEY_CATEGORY = "categoryId"
    }
}
