package com.vkoukoutsas.taskmonium.core.model

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * The app's areas (FIT-10): app usage, fitness from Health Connect, (CUS-01) the user's own goals, logged by hand, and
 * (CMB-01) combined goals, met by either of two goals of any area.
 */
enum class TrackingDomain { SCREEN_TIME, FITNESS, CUSTOM, COMBINED }

/**
 * Values Health Connect aggregates over time, stored per hour under [key] (`fitness_hourly.metric`). Only steps are
 * imported now (FIT scope 2026-11-30); distance or calories would be new entries here, with no schema change.
 */
enum class FitnessMetric(val key: String) {
    STEPS("steps"),
    ;

    companion object {
        fun fromKey(key: String): FitnessMetric? = entries.firstOrNull { it.key == key }
    }
}

/** Activity types the app reads from Health Connect sessions, stored by [key] (`activity_sessions.activity`). */
enum class ActivityType(val key: String) {
    WALKING("walking"),
    HIKING("hiking"),

    /** Outdoor bike and e-bike: Health Connect has no separate e-bike type. */
    BIKING("biking"),
    BIKING_STATIONARY("biking_stationary"),
    ;

    val group: ActivityGroup get() = ActivityGroup.entries.first { this in it.types }

    companion object {
        fun fromKey(key: String): ActivityType? = entries.firstOrNull { it.key == key }
    }
}

/** What goals and the Fitness tab group activities by. Stored by name in `usage_rules.target_activity`. */
enum class ActivityGroup(val types: Set<ActivityType>, val label: String) {
    WALKING_HIKING(setOf(ActivityType.WALKING, ActivityType.HIKING), "Walking & hiking"),
    CYCLING(setOf(ActivityType.BIKING, ActivityType.BIKING_STATIONARY), "Cycling"),
}

/**
 * The exercise types whose sessions are stored (FIT-05). What else is imported is the set of importers over
 * [HealthDataType] (HCD-02/03); growing either makes the next sync import the new items' history without touching
 * what is already stored.
 */
object TrackedFitnessData {
    val activities: Set<ActivityType> = ActivityType.entries.toSet()
}

/** One hour of an aggregated metric. No row means Health Connect had no data for that hour, which differs from 0. */
data class FitnessHour(val metric: FitnessMetric, val startMillis: Long, val value: Double)

/** A walk, hike or ride as Health Connect recorded it. */
data class ActivitySession(
    /** Health Connect record id. */
    val id: String,
    val startMillis: Long,
    val endMillis: Long,
    val type: ActivityType,
    val title: String?,
    /** App that recorded it (data origin). */
    val sourcePackage: String,
    /** Duration minus pauses. */
    val activeMillis: Long,
    /** Entered by hand in an app rather than recorded. */
    val isManual: Boolean = false,
    /** The recording's UTC offset, to show "07:10 London time" after travel. */
    val zoneOffsetSeconds: Int? = null,
    /** Steps during the session from its own source (null = none recorded). */
    val steps: Long? = null,
) {
    val durationMillis: Long get() = endMillis - startMillis
}

/**
 * Sessions that overlap in time, e.g. the same ride recorded by the watch and a cycling app. They count once: their
 * time is the union of their intervals, reduced by the share of pauses ([activeMillisIn]).
 */
data class ActivityCluster(val sessions: List<ActivitySession>) {
    init {
        require(sessions.isNotEmpty())
    }

    /** The session shown for the cluster: the longest recording. */
    val primary: ActivitySession get() = sessions.maxBy { it.durationMillis }
    val startMillis: Long get() = sessions.minOf { it.startMillis }
    val endMillis: Long get() = sessions.maxOf { it.endMillis }
    val type: ActivityType get() = primary.type

    /** Other apps that recorded the same activity. */
    val alsoRecordedBy: List<String> get() = sessions.map { it.sourcePackage }.distinct() - primary.sourcePackage

    /** Active time inside `[from, to)`: union of the intervals there × the cluster's active share. */
    fun activeMillisIn(from: Long, to: Long): Long {
        val union = unionMillis(sessions.map { it.startMillis to it.endMillis }, from, to)
        val duration = sessions.sumOf { it.durationMillis }
        if (duration <= 0) return 0
        val activeShare = sessions.sumOf { it.activeMillis.coerceIn(0, it.durationMillis) }.toDouble() / duration
        return (union * activeShare).toLong()
    }

    companion object {
        /** Groups [sessions] into clusters of overlapping recordings, oldest first. */
        fun of(sessions: List<ActivitySession>): List<ActivityCluster> {
            val clusters = mutableListOf<MutableList<ActivitySession>>()
            var clusterEnd = Long.MIN_VALUE
            sessions.sortedBy { it.startMillis }.forEach { session ->
                if (clusters.isEmpty() || session.startMillis >= clusterEnd) {
                    clusters += mutableListOf(session)
                    clusterEnd = session.endMillis
                } else {
                    clusters.last() += session
                    clusterEnd = maxOf(clusterEnd, session.endMillis)
                }
            }
            return clusters.map { ActivityCluster(it) }
        }

        /** Length of the union of [intervals] clipped to `[from, to)`. */
        fun unionMillis(intervals: List<Pair<Long, Long>>, from: Long, to: Long): Long {
            var total = 0L
            var coveredUntil = from
            intervals.map { (s, e) -> maxOf(s, from) to minOf(e, to) }
                .filter { (s, e) -> e > s }
                .sortedBy { it.first }
                .forEach { (s, e) ->
                    val start = maxOf(s, coveredUntil)
                    if (e > start) {
                        total += e - start
                        coveredUntil = e
                    }
                }
            return total
        }
    }
}

/** Activity time and count of one group in a period; [sessions] counts clusters that start in the period. */
data class ActivityTotals(val activeMillis: Long, val sessions: Int)

/** Health Connect on this phone (FIT-01). */
enum class HealthAvailability {
    AVAILABLE,

    /** Android 12–13 without the Health Connect app. */
    NOT_INSTALLED,

    /** Installed but too old for this app. */
    UPDATE_REQUIRED,

    /** No Health Connect here (e.g. a work profile or an unsupported device). */
    UNSUPPORTED,
}

/** What the user allowed in Health Connect (FIT-02). */
data class HealthPermissionState(
    val steps: Boolean,
    val exercise: Boolean,
    /** Read data older than 30 days before the first grant. */
    val history: Boolean,
    /** Read while the app isn't open: hourly sync and fitness reminders. */
    val background: Boolean,
    /** Whether this Health Connect version offers the history / background permissions at all. */
    val historyAvailable: Boolean = true,
    val backgroundAvailable: Boolean = true,
    /** HCD-02: other granted data types (everything but [steps] and [exercise]). */
    val otherTypes: Set<HealthDataType> = emptySet(),
    /**
     * HCD-12: the types this build declares and this Health Connect supports, i.e. what may be asked for. Release
     * builds declare only the types a shipped feature uses (H6); the owner's debug build declares all.
     */
    val offered: Set<HealthDataType> = DEFAULT_OFFERED,
    /** HCD-10: every exercise route may be read ([routesOffered]: this build declares that permission). */
    val routes: Boolean = false,
    val routesOffered: Boolean = false,
) {
    val anyData: Boolean get() = steps || exercise || otherTypes.isNotEmpty()

    /** Every data type this app may read now. */
    val readable: Set<HealthDataType>
        get() = buildSet {
            if (steps) add(HealthDataType.STEPS)
            if (exercise) add(HealthDataType.EXERCISE)
            addAll(otherTypes)
        }

    /** HCD-12: offered types that are not allowed: shown as "not allowed", never as "no data". */
    val notAllowed: Set<HealthDataType> get() = offered - readable

    companion object {
        /** What every build declares (FIT-02). */
        val DEFAULT_OFFERED: Set<HealthDataType> = setOf(HealthDataType.STEPS, HealthDataType.EXERCISE)

        val NONE = HealthPermissionState(steps = false, exercise = false, history = false, background = false)
    }
}

/**
 * HCD-12: stored rows per type, for Settings: hours with data for hourly types (the type's fullest metric), sessions
 * for exercise, nights for sleep, records otherwise. Rows deleted in Health Connect are not counted.
 */
object HealthStoredCounts {
    fun of(
        hourCounts: Map<String, Int>,
        sessions: Int,
        nights: Int,
        records: Map<String, Int>,
        sensitive: Map<String, Int>,
    ): Map<HealthDataType, Int> = HealthDataType.entries.associateWith { type ->
        when (type.storage) {
            HealthStorage.HOURLY -> HourlyMetrics.of(type).maxOfOrNull { hourCounts[it.key] ?: 0 } ?: 0
            HealthStorage.EXERCISE -> sessions
            HealthStorage.SLEEP -> nights
            HealthStorage.RECORD -> records[type.key] ?: 0
            HealthStorage.SENSITIVE -> sensitive[type.key] ?: 0
        }
    }.filterValues { it > 0 }
}

/** Progress of the one-time history import (FIT-06). */
data class FitnessImportState(
    val running: Boolean,
    val done: Boolean,
    /** Oldest day reached so far (the import goes newest first). */
    val importedBackTo: LocalDate?,
    /** The oldest data Health Connect has; null until found. */
    val floor: LocalDate?,
    /** Paused because Health Connect asked to slow down, continues later. */
    val pausedByRateLimit: Boolean = false,
) {
    /** 0..1 of the days between today and the floor; null when unknown. */
    fun fraction(today: LocalDate): Float? = floor?.let { oldest ->
        val total = ChronoUnit.DAYS.between(oldest, today).coerceAtLeast(1)
        when (val reached = importedBackTo) {
            null -> 0f
            else -> ChronoUnit.DAYS.between(reached, today).coerceIn(0, total).toFloat() / total
        }
    }

    companion object {
        val IDLE = FitnessImportState(running = false, done = false, importedBackTo = null, floor = null)
    }
}

/** Where fitness data stands: connection, last sync, import. */
data class FitnessSyncStatus(
    val availability: HealthAvailability,
    val permissions: HealthPermissionState,
    /** The user turned fitness on ("Show fitness"). */
    val enabled: Boolean,
    val lastSyncAt: Long?,
    val lastSyncFailed: Boolean,
    val import: FitnessImportState,
    /** Disconnected in Settings; imported data is kept and shown. */
    val disconnectedAt: Long?,
    /** HCD-12: types whose history import has finished (every item of the type). */
    val importedTypes: Set<HealthDataType> = emptySet(),
) {
    val connected: Boolean get() = availability == HealthAvailability.AVAILABLE && permissions.anyData
}

/** Result of a sync or import step (FIT-04..07). A failure never changes stored data. */
sealed interface FitnessSyncResult {
    /** [recordsWritten]: rows of every other kind (records, sleep sessions), HCD-03. */
    data class Success(val hoursWritten: Int, val sessionsWritten: Int, val recordsWritten: Int = 0) :
        FitnessSyncResult

    /** HCD-03: the import used its read budget for this run; the next run continues at the saved cursor. */
    data object Paused : FitnessSyncResult
    data object NotConnected : FitnessSyncResult
    data object Unavailable : FitnessSyncResult
    data object RateLimited : FitnessSyncResult
    data class Failed(val cause: Throwable) : FitnessSyncResult
}
