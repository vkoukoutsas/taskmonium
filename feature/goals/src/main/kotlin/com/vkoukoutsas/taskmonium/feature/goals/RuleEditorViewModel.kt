package com.vkoukoutsas.taskmonium.feature.goals

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.GoalEntryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.domain.ObserveRuleProgressUseCase
import com.vkoukoutsas.taskmonium.core.domain.RuleTargetInfo
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProblem
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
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

/**
 * What the editor is changing. [target] = null: nothing chosen yet. [amount] is in the target's unit: minutes for
 * screen time and activity time, steps, or sessions.
 */
data class RuleForm(
    val target: RuleTarget?,
    val type: RuleType = RuleType.LIMIT,
    val amount: Int = DEFAULT_MINUTES,
    val days: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    val enabled: Boolean = true,
    val period: RulePeriod = RulePeriod.Daily,
    /** CUS-05: a custom goal's name. */
    val name: String = "",
    /** CUS-08 (D3): null = no reminder, [UsageRule.REMINDER_ANY_TIME], or a minute of the day. */
    val reminderMinute: Int? = null,
    /** CMB-07: met on this many days or weeks of [period]; null = once over the whole period. */
    val repeat: RuleRepeat? = null,
) {
    /** CMB-07: what [amount] is for: one day or week of a repeat count, otherwise [period]. */
    val amountPeriod: RulePeriod
        get() = when (repeat?.unit) {
            RepeatUnit.DAY -> RulePeriod.Daily
            RepeatUnit.WEEK -> RulePeriod.Weekly
            null -> period
        }

    /** The metric of the target; screen time while nothing is chosen. */
    val metric: RuleMetric get() = target?.metric ?: RuleMetric.SCREEN_TIME

    val custom: RuleTarget.Custom? get() = target as? RuleTarget.Custom

    companion object {
        const val DEFAULT_MINUTES = 60

        /** A new fitness goal: 8,000 steps a day. */
        val NEW_FITNESS = RuleForm(
            target = RuleTarget.Fitness(RuleMetric.STEPS),
            type = RuleType.MIN_GOAL,
            amount = AmountPresets.default(RuleMetric.STEPS, RulePeriod.Daily),
        )

        /** CUS-05: a new custom goal: done once a day, no reminder. */
        val NEW_CUSTOM = RuleForm(target = RuleTarget.Custom(), type = RuleType.MIN_GOAL, amount = 1)
    }
}

/** Which kind of target the "What" chips show. */
enum class TargetKind { APP, CATEGORY, TOTAL }

/** FIT-13: what a fitness goal counts. */
enum class FitnessChoice(val metric: RuleMetric?, val group: ActivityGroup?, @param:StringRes val labelRes: Int) {
    STEPS(RuleMetric.STEPS, null, R.string.goals_fitness_steps),
    WALKING_HIKING(null, ActivityGroup.WALKING_HIKING, R.string.goals_fitness_walking_hiking),
    CYCLING(null, ActivityGroup.CYCLING, R.string.goals_fitness_cycling),
    ANY(null, null, R.string.goals_fitness_any),
}

sealed interface RuleEditorUiState {
    data object Loading : RuleEditorUiState

    /** The rule was deleted meanwhile. */
    data object NotFound : RuleEditorUiState

    data class Editing(
        val form: RuleForm,
        val isNew: Boolean,
        /** Screen time or fitness: decides which sections the editor shows. */
        val domain: TrackingDomain,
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
        /** CUS-05 (D8): entries a delete would remove, named in the confirmation. */
        val entryCount: Int = 0,
        val isArchived: Boolean = false,
        /** UX-13: the form differs from what was opened, so closing asks before discarding. */
        val isDirty: Boolean = false,
        /** REV-21: raw text in the direct numeric amount field; stays in sync with [form.amount] when valid. */
        val amountInput: String = form.amount.toString(),
    ) : RuleEditorUiState {
        val fitnessChoice: FitnessChoice?
            get() = (form.target as? RuleTarget.Fitness)?.let { target ->
                if (target.metric == RuleMetric.STEPS) {
                    FitnessChoice.STEPS
                } else {
                    FitnessChoice.entries.first { it.metric == null && it.group == target.group }
                }
            }
    }
}

sealed interface RuleEditorEvent {
    data class SelectKind(val kind: TargetKind) : RuleEditorEvent
    data class SelectApp(val packageName: String) : RuleEditorEvent
    data class SelectCategory(val categoryId: Long) : RuleEditorEvent
    data class SetType(val type: RuleType) : RuleEditorEvent

    /** The amount in the target's unit (minutes, steps, sessions). */
    data class SetAmount(val amount: Int) : RuleEditorEvent

    /** REV-21: direct numeric entry in the amount field; validated without clamping while typing. */
    data class SetAmountInput(val text: String) : RuleEditorEvent
    data class ToggleDay(val day: DayOfWeek) : RuleEditorEvent
    data class SetDays(val days: Set<DayOfWeek>) : RuleEditorEvent
    data class SetEnabled(val enabled: Boolean) : RuleEditorEvent

    /** Every day, each week, each month or custom dates; the amount is for the whole period. */
    data class SetPeriod(val period: RulePeriod) : RuleEditorEvent

    /** CMB-07: met on [count] days or weeks of the period; [unit] null = once over the whole period. */
    data class SetRepeat(val unit: RepeatUnit?, val count: Int) : RuleEditorEvent

    /** FIT-13: steps, or an activity group (or any activity). */
    data class SelectFitness(val choice: FitnessChoice) : RuleEditorEvent

    /** FIT-13: count an activity's minutes or its sessions. */
    data class SetActivityMeasure(val metric: RuleMetric) : RuleEditorEvent

    /** CUS-05: a custom goal's name, emoji, kind, unit and "+" step. */
    data class SetName(val name: String) : RuleEditorEvent
    data class SetIcon(val icon: String?) : RuleEditorEvent
    data class SetCustomKind(val kind: CustomKind) : RuleEditorEvent
    data class SetUnit(val unit: String) : RuleEditorEvent
    data class SetStep(val step: Int) : RuleEditorEvent

    /** CUS-08 (D3): null = off, [UsageRule.REMINDER_ANY_TIME] or a minute of the day. */
    data class SetReminder(val minute: Int?) : RuleEditorEvent
    data object Save : RuleEditorEvent
    data object Delete : RuleEditorEvent

    /** CUS-10: hides a custom goal and keeps its entries; restore from the archived list. */
    data object Archive : RuleEditorEvent
}

/**
 * GOAL-02 / FIT-13 / CUS-05: create or edit a rule. Opened empty, for a rule ([KEY_RULE] > 0), prefilled with an app
 * (DET-04, [KEY_PACKAGE]) or a category ([KEY_CATEGORY]), or as a new fitness or custom goal ([KEY_DOMAIN]).
 * Validation is the model's own, so editor and repository agree.
 */
@HiltViewModel
@Suppress("TooManyFunctions")
class RuleEditorViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val ruleRepository: UsageRuleRepository,
    appRepository: AppRepository,
    categoryRepository: CategoryRepository,
    private val entryRepository: GoalEntryRepository,
    private val timeSource: TimeSource,
    @param:ApplicationContext private val context: Context,
) : ViewModel() {

    private val ruleId: Long = savedStateHandle.get<Long>(KEY_RULE) ?: 0L
    private val presetPackage: String? = savedStateHandle.get<String>(KEY_PACKAGE)
    private val presetCategory: Long = savedStateHandle.get<Long>(KEY_CATEGORY) ?: 0L
    private val presetDomain: TrackingDomain = savedStateHandle.get<String>(KEY_DOMAIN)
        ?.let { name -> TrackingDomain.entries.firstOrNull { it.name == name } }
        ?: TrackingDomain.SCREEN_TIME
    private val template: GoalTemplate? = GoalTemplate.named(savedStateHandle.get<String>(KEY_TEMPLATE))

    private var original: UsageRule? = null
    private val form = MutableStateFlow<RuleForm?>(null)

    /** The form as opened, to tell whether there is anything to lose (UX-13). */
    private var openedForm: RuleForm? = null
    private val kind = MutableStateFlow<TargetKind?>(null)
    private val amountInput = MutableStateFlow<String?>(null)
    private val showProblems = MutableStateFlow(false)
    private val notFound = MutableStateFlow(false)
    private val entryCount = MutableStateFlow(0)

    private val _closed = Channel<Int>(Channel.CONFLATED)

    /** Emits a string resource id once saved, archived or deleted: the screen closes and shows this (UX-31). */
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
                    target = rule.target,
                    type = rule.type,
                    amount = rule.amount,
                    days = rule.activeDays,
                    enabled = rule.enabled,
                    period = rule.period,
                    name = if (rule.target is RuleTarget.Custom) rule.targetLabel.orEmpty() else "",
                    reminderMinute = rule.reminderMinute,
                    repeat = rule.repeat,
                )
                kind.value = rule.target.kind()
                if (rule.target is RuleTarget.Custom) entryCount.value = entryRepository.countEntries(rule.uid)
            } else if (template != null) {
                // UX-32: an example from the empty Goals screen, saved only on Save.
                val prefilled = template.form(context.resources)
                form.value = prefilled
                kind.value = prefilled.target?.kind()
            } else if (presetDomain == TrackingDomain.FITNESS) {
                form.value = RuleForm.NEW_FITNESS
            } else if (presetDomain == TrackingDomain.CUSTOM) {
                form.value = RuleForm.NEW_CUSTOM
            } else {
                val target = presetPackage?.let(RuleTarget::App)
                    ?: presetCategory.takeIf { it > 0 }?.let(RuleTarget::CategoryTarget)
                form.value = RuleForm(target)
                kind.value = target?.kind()
            }
            openedForm = form.value
            restoreDraft()
        }
        // REV-25: the unsaved form survives the process being killed in the background.
        viewModelScope.launch {
            form.collect { current ->
                val opened = openedForm
                if (current != null && opened != null) {
                    if (current != opened) {
                        savedStateHandle[FormDraft.KEY_RULE_DRAFT] = FormDraft.encode(current)
                    } else {
                        savedStateHandle.remove<String>(FormDraft.KEY_RULE_DRAFT) // edited back to what was saved
                    }
                }
            }
        }
    }

    /** REV-25: the form as it was before the process died, when there is one. */
    private fun restoreDraft() {
        val draft = savedStateHandle.get<String>(FormDraft.KEY_RULE_DRAFT)?.let(FormDraft::decodeRuleForm) ?: return
        form.value = draft
        kind.value = draft.target?.kind()
    }

    private val lists = combine(appRepository.observeApps(), categoryRepository.observeCategories()) { apps, cats ->
        apps.filterNot { it.isExcluded }.sortedBy { it.label.lowercase() } to cats
    }

    private val flags = combine(showProblems, notFound, entryCount, ::Triple)

    val uiState: StateFlow<RuleEditorUiState> = combine(form, kind, flags, amountInput, lists) {
            current,
            currentKind,
            (show, missing, entries),
            rawInput,
            (apps, categories),
        ->
        when {
            missing -> RuleEditorUiState.NotFound

            current == null -> RuleEditorUiState.Loading

            else -> RuleEditorUiState.Editing(
                entryCount = entries,
                isArchived = original?.isArchived == true,
                form = current,
                isNew = ruleId == 0L,
                domain = original?.domain ?: current.target?.metric?.domain ?: presetDomain,
                apps = apps,
                categories = categories,
                target = describeTarget(current, apps, categories),
                draftLabel = original?.takeIf { it.target == RuleTarget.NoTarget }?.targetLabel,
                problems = problems(current, rawInput),
                showProblems = show,
                kind = currentKind,
                isDirty = isDirty(current, rawInput),
                amountInput = rawInput ?: current.amount.toString(),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RuleEditorUiState.Loading)

    fun onEvent(event: RuleEditorEvent) {
        when (event) {
            is RuleEditorEvent.SelectKind -> selectKind(event.kind)
            is RuleEditorEvent.SetAmountInput -> setAmountInput(event.text)
            RuleEditorEvent.Save -> save()
            RuleEditorEvent.Delete -> delete()
            RuleEditorEvent.Archive -> archive()
            else -> applyFormEvent(event)
        }
    }

    private fun applyFormEvent(event: RuleEditorEvent) {
        when (event) {
            is RuleEditorEvent.SetPeriod, is RuleEditorEvent.SetRepeat -> editPeriodOrRepeat(event)

            is RuleEditorEvent.SetAmount,
            is RuleEditorEvent.SelectFitness,
            is RuleEditorEvent.SetActivityMeasure,
            is RuleEditorEvent.SetCustomKind,
            -> {
                amountInput.value = null
                edit { it.applying(event) }
            }

            else -> edit { it.applying(event) }
        }
    }

    /** Plain form edits: target, type, amount, period, days, on/off, and a custom goal's fields. */
    @Suppress("CyclomaticComplexMethod")
    private fun RuleForm.applying(event: RuleEditorEvent): RuleForm = when (event) {
        is RuleEditorEvent.SelectApp -> copy(target = RuleTarget.App(event.packageName))

        is RuleEditorEvent.SelectCategory -> copy(target = RuleTarget.CategoryTarget(event.categoryId))

        is RuleEditorEvent.SetType -> withType(event.type)

        is RuleEditorEvent.SetName -> copy(name = event.name.take(UsageRule.MAX_NAME_LENGTH))

        is RuleEditorEvent.SetIcon -> withCustom { copy(icon = event.icon?.takeIf { it.isNotBlank() }) }

        is RuleEditorEvent.SetCustomKind -> withCustomKind(event.kind)

        is RuleEditorEvent.SetUnit -> withCustom {
            copy(unit = event.unit.take(RuleTarget.Custom.MAX_UNIT_LENGTH).takeIf { it.isNotBlank() })
        }

        is RuleEditorEvent.SetStep -> withCustom { copy(step = event.step.coerceIn(1, RuleTarget.Custom.MAX_STEP)) }

        is RuleEditorEvent.SetReminder -> copy(reminderMinute = event.minute)

        is RuleEditorEvent.SetAmount -> copy(amount = event.amount.coerceIn(metric.minPerDay, maxAmount(amountPeriod)))

        is RuleEditorEvent.SetPeriod -> withPeriod(event.period)

        is RuleEditorEvent.SetRepeat -> withRepeat(event.unit, event.count)

        is RuleEditorEvent.ToggleDay -> withDays(if (event.day in days) days - event.day else days + event.day)

        is RuleEditorEvent.SetDays -> withDays(event.days)

        is RuleEditorEvent.SetEnabled -> copy(enabled = event.enabled)

        is RuleEditorEvent.SelectFitness -> selectFitness(event.choice)

        is RuleEditorEvent.SetActivityMeasure -> withFitnessTarget(
            RuleTarget.Fitness(event.metric, (target as? RuleTarget.Fitness)?.group),
        )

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
            _closed.send(R.string.goals_msg_deleted)
        }
    }

    private fun archive() {
        viewModelScope.launch {
            if (ruleId > 0) ruleRepository.setArchived(ruleId, timeSource.nowMillis())
            _closed.send(R.string.goals_msg_archived)
        }
    }

    private fun edit(block: (RuleForm) -> RuleForm) = form.update { it?.let(block) }

    private fun setAmountInput(text: String) {
        val current = form.value ?: return
        amountInput.value = text
        val parsed = text.toIntOrNull() ?: return
        if (parsed in current.metric.minPerDay..current.maxAmount(current.amountPeriod)) {
            form.value = current.copy(amount = parsed)
        }
    }

    private fun editPeriodOrRepeat(event: RuleEditorEvent) {
        val previous = form.value ?: return
        val updated = previous.applying(event)
        val raw = amountInput.value
        val parsed = raw?.toIntOrNull()
        val inRange = parsed != null && parsed in updated.metric.minPerDay..updated.maxAmount(updated.amountPeriod)
        form.value = when {
            updated.amount != previous.amount -> {
                amountInput.value = null
                updated
            }

            raw != null && inRange -> updated.copy(amount = parsed)

            else -> updated
        }
    }

    private fun isDirty(current: RuleForm, rawInput: String?): Boolean {
        val opened = openedForm ?: return false
        return current != opened || (rawInput != null && rawInput.toIntOrNull() != opened.amount)
    }

    private fun save() {
        val current = form.value ?: return
        if (problems(current, amountInput.value).isNotEmpty()) {
            showProblems.value = true
            return
        }
        viewModelScope.launch {
            // The target's current name is kept as label: shown if the app is uninstalled or the category deleted.
            val (apps, categories) = lists.first()
            val label = if (current.custom != null) {
                current.name.trim()
            } else {
                describeTarget(current, apps, categories)?.name ?: original?.targetLabel
            }
            ruleRepository.saveRule(rule(current, current.target ?: RuleTarget.NoTarget).copy(targetLabel = label))
            _closed.send(R.string.goals_msg_saved)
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

    /** The model's checks, plus "choose a target" while none is chosen and out-of-range raw numeric input. */
    private fun problems(form: RuleForm, rawInput: String? = amountInput.value): Set<RuleProblem> {
        val target = form.target
        val base = if (target == null) {
            rule(form, RuleTarget.NoTarget).copy(enabled = true).problems()
        } else {
            rule(form, target).problems()
        }
        if (rawInput == null) return base
        val parsed = rawInput.toIntOrNull()
        val inRange = parsed != null && parsed in form.metric.minPerDay..form.maxAmount(form.amountPeriod)
        return if (inRange) base else base + RuleProblem.AMOUNT_OUT_OF_RANGE
    }

    private fun rule(form: RuleForm, target: RuleTarget) = UsageRule(
        id = original?.id ?: 0,
        target = target,
        type = form.type,
        amount = form.amount,
        activeDays = form.days,
        enabled = form.enabled,
        uid = original?.uid.orEmpty(),
        targetLabel = if (target is RuleTarget.Custom) form.name.trim() else original?.targetLabel,
        period = form.period,
        reminderMinute = form.reminderMinute,
        archivedAt = original?.archivedAt,
        repeat = form.repeat,
        createdAt = original?.createdAt,
    )

    private fun RuleTarget.kind(): TargetKind? = when (this) {
        is RuleTarget.App -> TargetKind.APP
        is RuleTarget.CategoryTarget -> TargetKind.CATEGORY
        RuleTarget.TotalScreenTime -> TargetKind.TOTAL
        RuleTarget.NoTarget -> TargetKind.CATEGORY
        is RuleTarget.Fitness, is RuleTarget.Custom, is RuleTarget.Combined -> null
    }

    internal companion object {
        const val KEY_RULE = "ruleId"
        const val KEY_PACKAGE = "packageName"
        const val KEY_CATEGORY = "categoryId"
        const val KEY_DOMAIN = "domain"
        const val KEY_TEMPLATE = "template"
    }
}

/** GOAL-02 / FIT-13: presets, usual amounts and −/+ steps per metric and period. */
@Suppress("MagicNumber", "CyclomaticComplexMethod") // the preset amounts themselves, per metric and period
internal object AmountPresets {
    fun presets(metric: RuleMetric, period: RulePeriod): List<Int> = when (metric) {
        RuleMetric.SCREEN_TIME -> presetsFor(period)

        RuleMetric.STEPS -> when (period) {
            RulePeriod.Daily -> listOf(5_000, 8_000, 10_000, 12_000)
            RulePeriod.Weekly, is RulePeriod.Custom -> listOf(35_000, 50_000, 60_000, 70_000)
            else -> listOf(150_000, 250_000, 300_000)
        }

        RuleMetric.ACTIVITY_MINUTES -> when (period) {
            RulePeriod.Daily -> listOf(20, 30, 45, 60)
            RulePeriod.Weekly, is RulePeriod.Custom -> listOf(90, 150, 300)
            else -> listOf(600, 900, 1200)
        }

        RuleMetric.ACTIVITY_SESSIONS -> when (period) {
            RulePeriod.Daily -> listOf(1, 2)
            RulePeriod.Weekly, is RulePeriod.Custom -> listOf(1, 2, 3, 5)
            else -> listOf(4, 8, 12)
        }

        RuleMetric.CUSTOM_COUNT -> when (period) {
            RulePeriod.Daily -> listOf(1, 2, 3, 5, 8)
            RulePeriod.Weekly -> listOf(1, 2, 3, 5, 7)
            is RulePeriod.Once -> listOf(1, 10, 50, 100)
            else -> listOf(1, 4, 10, 20, 30)
        }

        RuleMetric.COMBINED -> listOf(UsageRule.COMBINED_AMOUNT)
    }

    /** The usual amount when a metric is picked: 8,000 steps a day, 150 minutes a week, 3 sessions a week… */
    fun default(metric: RuleMetric, period: RulePeriod): Int = when (metric) {
        RuleMetric.SCREEN_TIME -> RuleForm.DEFAULT_MINUTES
        RuleMetric.STEPS -> presets(metric, period)[1]
        RuleMetric.ACTIVITY_MINUTES -> presets(metric, period)[1]
        RuleMetric.ACTIVITY_SESSIONS -> if (period == RulePeriod.Daily) 1 else presets(metric, period)[2]
        RuleMetric.CUSTOM_COUNT -> 1
        RuleMetric.COMBINED -> UsageRule.COMBINED_AMOUNT
    }

    /** −/+ step for [amount]: 5 / 15 / 60 minutes, 500 / 1,000 steps, 1 session. */
    fun step(metric: RuleMetric, amount: Int): Int = when (metric) {
        RuleMetric.STEPS -> if (amount < 10_000) 500 else 1_000

        RuleMetric.ACTIVITY_SESSIONS, RuleMetric.COMBINED -> 1

        RuleMetric.CUSTOM_COUNT -> when {
            amount < 20 -> 1
            amount < 200 -> 5
            else -> 50
        }

        RuleMetric.SCREEN_TIME, RuleMetric.ACTIVITY_MINUTES -> when {
            amount < 30 -> 5
            amount < 240 -> 15
            else -> 60
        }
    }
}
