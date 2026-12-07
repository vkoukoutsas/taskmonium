package com.vkoukoutsas.taskmonium.feature.today

import com.vkoukoutsas.taskmonium.core.domain.FitnessPeriodSummary
import com.vkoukoutsas.taskmonium.core.model.CategoryUsage
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.DeviceInfo
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.PeriodUsage
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import java.time.LocalDate

sealed interface TodayUiState {
    data object Loading : TodayUiState

    /** Usage access is off (never granted, or revoked in Settings). */
    data object NoUsageAccess : TodayUiState

    data class Success(
        val period: UsagePeriod,
        val today: LocalDate,
        val canGoBack: Boolean,
        val canGoForward: Boolean,
        /** Apps (most used first), chart buckets and stats for [period]. */
        val usage: PeriodUsage,
        val isRefreshing: Boolean,
        val refreshStatus: RefreshStatus = RefreshStatus(),
        /** Today's goals and limits (GOAL-04/05); shown only on the current Day, the period rules are about. */
        val rules: List<RuleProgress> = emptyList(),
        /** TODAY-05: the period's tracked usage by category (Uncategorized last). */
        val categoryGroups: List<CategoryUsage> = emptyList(),
        /** DATA-10: whose usage is shown; the chips appear only once another phone was imported. */
        val devices: DeviceChoice = DeviceChoice(),
        /** FIT-18: today's steps and activity, null when fitness is off or nothing is recorded today. */
        val fitness: FitnessToday? = null,
    ) : TodayUiState {
        val isCurrent: Boolean get() = period.isCurrent(today)

        /** FIT-18: fitness next to screen time, on the current Day only. */
        val showsFitness: Boolean get() = period is UsagePeriod.Day && isCurrent && fitness != null

        /** The rules describe today: the summary and badges appear on the current Day only. */
        val showsRules: Boolean get() = period is UsagePeriod.Day && isCurrent && rules.isNotEmpty()

        // Daily rules only: weekly or monthly progress isn't "today's" (it lives on the Goals tab).
        private val activeRules get() = rules.filter { it.status in ACTIVE && it.rule.period == RulePeriod.Daily }
        val limits: List<RuleProgress> get() = activeRules.filter { it.rule.type.isCap }
        val goals: List<RuleProgress> get() = activeRules.filter { it.rule.type == RuleType.MIN_GOAL }
        val limitsRespected: Int get() = limits.count { it.status != RuleStatus.EXCEEDED }
        val goalsReached: Int get() = goals.count { it.status == RuleStatus.REACHED }

        /** GOAL-05: the worst state of the app's own limits today (EXCEEDED over WARNING), null when fine. */
        fun limitBadge(packageName: String): RuleStatus? = if (!showsRules) {
            null
        } else {
            limits.filter { it.rule.target == RuleTarget.App(packageName) && it.status.needsAttention }
                .maxByOrNull { it.status.ordinal }?.status
        }
    }
}

/**
 * Freshness of the stored usage (TRK-13). The screen keeps showing stored data whatever happens here.
 * @property lastSuccessAt last successful copy from the OS (wall clock millis), null = never on this install.
 * @property lastAttemptFailed the latest refresh failed; stored data is older than it should be.
 * @property isStale no successful refresh for longer than [TodayViewModel.STALE_AFTER_MILLIS].
 */
data class RefreshStatus(
    val lastSuccessAt: Long? = null,
    val lastAttemptFailed: Boolean = false,
    val isStale: Boolean = false,
) {
    /** Show the status row (with Retry) instead of silently showing old numbers. */
    val needsAttention: Boolean get() = lastAttemptFailed || isStale
}

/** FIT-18 (A-FIT-18): today's fitness on the Screen time tab. [steps] null = no step data today (not 0). */
data class FitnessToday(val steps: Long?, val activeMillis: Long) {
    companion object {
        /** Null when nothing is recorded today, so the card stays away on days without a phone or watch. */
        fun of(summary: FitnessPeriodSummary): FitnessToday? {
            val active = summary.groups.values.sumOf { it.activeMillis }
            return if (summary.steps == null && active == 0L) null else FitnessToday(summary.steps, active)
        }
    }
}

/** DATA-10: the applied filter and the imported phones it can pick from. */
data class DeviceChoice(
    val filter: DeviceFilter = DeviceFilter.ThisPhone,
    val others: List<DeviceInfo> = emptyList(),
) {
    val isShown: Boolean get() = others.isNotEmpty()
}

sealed interface TodayEvent {
    /** Range selector (RANGE-04). Keeps the place: viewing September then picking Week shows September's first week. */
    data class SelectKind(val kind: PeriodKind) : TodayEvent

    /** ◀ / ▶ / "Now" (RANGE-05). */
    data object Previous : TodayEvent
    data object Next : TodayEvent
    data object GoToNow : TodayEvent

    /** Period picker (RANGE-07). Clamped to [first recorded day, today]. */
    data class SelectPeriod(val period: UsagePeriod) : TodayEvent

    data object Refresh : TodayEvent

    /** DATA-10: this phone, all devices or one imported phone; saved for the next visit. */
    data class SelectDevices(val filter: DeviceFilter) : TodayEvent

    /** Screen became visible: re-check access and pull fresh events. */
    data object Resumed : TodayEvent
}

private val ACTIVE = setOf(RuleStatus.ON_TRACK, RuleStatus.WARNING, RuleStatus.EXCEEDED, RuleStatus.REACHED)
