package com.vkoukoutsas.taskmonium.feature.today

import com.vkoukoutsas.taskmonium.core.domain.FitnessPeriodSummary
import com.vkoukoutsas.taskmonium.core.domain.PeriodNavigation
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.BucketSize
import com.vkoukoutsas.taskmonium.core.model.BucketTotal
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
        /**
         * TODAY-06: the donut and the list below it, from one query: used categories (most used first) and Other
         * last (uncategorized and hidden apps). Not-tracked apps are never in it, not even their kept daily totals.
         */
        val breakdown: List<CategoryUsage> = emptyList(),
        /** DATA-10: whose usage is shown; the chips appear only once another phone was imported. */
        val devices: DeviceChoice = DeviceChoice(),
        /** FIT-18: today's steps and activity, null when fitness is off or nothing is recorded today. */
        val fitness: FitnessToday? = null,
        /** REV-26: current app search query and sort order applied in-memory over [usage]. */
        val searchQuery: String = "",
        val sortOrder: AppSortOrder = AppSortOrder.TIME,
        /** REV-26: index of the tapped chart bucket in [usage].buckets, null when none is selected. */
        val selectedBucketIndex: Int? = null,
    ) : TodayUiState {
        val isCurrent: Boolean get() = period.isCurrent(today)

        /** The donut's total: every app in [breakdown], hidden ones included. */
        val breakdownMillis: Long get() = breakdown.sumOf { it.foregroundMillis }

        /** Other holds hidden apps this period, so the donut's total can be above the tracked total. */
        val otherHasHiddenApps: Boolean
            get() = breakdown.any { group -> group.category == null && group.apps.any { it.app.isExcluded } }

        /**
         * TODAY-06 / REV-26: [breakdown] with each group's apps filtered by [searchQuery] and ordered by
         * [sortOrder]; while searching, groups without a match are left out.
         */
        val displayedGroups: List<CategoryUsage>
            get() {
                val query = searchQuery.trim()
                return breakdown.mapNotNull { group ->
                    val apps = sorted(group.apps.filter { query.isEmpty() || it.app.label.contains(query, true) })
                    group.copy(apps = apps).takeIf { query.isEmpty() || apps.isNotEmpty() }
                }
            }

        /** Every app of [displayedGroups] in list order. */
        val displayedApps: List<AppUsage> get() = displayedGroups.flatMap { it.apps }

        private fun sorted(apps: List<AppUsage>): List<AppUsage> = when (sortOrder) {
            AppSortOrder.TIME -> apps.sortedWith(
                compareByDescending<AppUsage> { it.foregroundMillis }
                    .thenByDescending { it.sessionCount }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.app.label }
                    .thenBy { it.app.packageName },
            )

            AppSortOrder.OPENS -> apps.sortedWith(
                compareByDescending<AppUsage> { it.sessionCount }
                    .thenByDescending { it.foregroundMillis }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.app.label }
                    .thenBy { it.app.packageName },
            )

            AppSortOrder.NAME -> apps.sortedWith(
                compareBy<AppUsage, String>(String.CASE_INSENSITIVE_ORDER) { it.app.label }
                    .thenBy { it.app.packageName },
            )
        }

        /** REV-26: the currently selected chart bucket, or null when nothing is selected. */
        val selectedBucket: BucketTotal?
            get() = selectedBucketIndex?.let { usage.buckets.getOrNull(it) }

        /** REV-26: daily bucket charts (7d / Week / Month) can drill into a selectable day. */
        val canDrillSelectedBucket: Boolean
            get() = selectedBucket?.takeIf { period.bucketSize == BucketSize.DAY }?.let { bucket ->
                PeriodNavigation.isSelectable(
                    UsagePeriod.Day(bucket.bucket.start.toLocalDate()),
                    today,
                    usage.firstRecordedDay,
                )
            } == true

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

/**
 * FIT-18 (A-FIT-18): today's fitness on the Screen time tab. [steps] null = no step data today (not 0).
 * [activeMillis] is the time of the groups the Fitness tab shows (rides, FIT-20), so the card matches what a tap opens.
 * Walks and hikes are still imported and count for goals, but have no place on the Fitness tab.
 */
data class FitnessToday(val steps: Long?, val activeMillis: Long) {
    companion object {
        /** What the Fitness tab lists (FIT-20: rides only); keep in step with `FitnessView.SHOWN_GROUPS`. */
        internal val SHOWN_GROUPS: Set<ActivityGroup> = setOf(ActivityGroup.CYCLING)

        /** Null when the Fitness tab would show nothing today, so the card never opens an empty landing. */
        fun of(summary: FitnessPeriodSummary): FitnessToday? {
            val active = SHOWN_GROUPS.sumOf { summary.groups[it]?.activeMillis ?: 0L }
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

    /** REV-26: filter the app list by name without re-querying the database. */
    data class SearchQueryChanged(val query: String) : TodayEvent

    /** REV-26: sort the app list by time, opens, or name. */
    data class SelectSortOrder(val sortOrder: AppSortOrder) : TodayEvent

    /** REV-26: tap a chart bar to inspect its bucket, or pass null to clear selection. */
    data class SelectBucket(val index: Int?) : TodayEvent

    /** REV-26: drill from a daily bucket (7d / Week / Month) into that day's Day view. */
    data class DrillIntoBucket(val index: Int) : TodayEvent
}

/** REV-26: sort order for the Screen Time app list. */
enum class AppSortOrder {
    TIME,
    OPENS,
    NAME,
}

private val ACTIVE = setOf(RuleStatus.ON_TRACK, RuleStatus.WARNING, RuleStatus.EXCEEDED, RuleStatus.REACHED)
