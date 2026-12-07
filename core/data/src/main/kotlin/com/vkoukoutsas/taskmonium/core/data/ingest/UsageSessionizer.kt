package com.vkoukoutsas.taskmonium.core.data.ingest

import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.usagestats.RawEventType
import com.vkoukoutsas.taskmonium.core.usagestats.RawUsageEvent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Turns the OS's raw event log into foreground sessions. Pure function -> exhaustively unit-tested.
 *
 * Rules (docs/USAGE_TRACKING.md#sessionization):
 *  1. A package is in the foreground while at least one of its activities is RESUMED.
 *     It leaves the foreground when its last resumed activity is PAUSED (or STOPPED, if PAUSED was missed).
 *  2. Screen off, keyguard shown, shutdown and startup close every open session: an activity can stay
 *     "resumed" behind a locked/dark screen, and that is not usage.
 *  3. A PAUSE/STOP for a package we haven't seen yet in the window means it was already in the foreground at
 *     [windowStart]: the session starts at windowStart (ends no later than the first screen-off in the window).
 *  4. Sessions still open at [windowEnd] are closed there (they'll be recomputed on the next run).
 *  5. Same-package sessions separated by <= [MERGE_GAP_MILLIS] are merged (activity switches inside one app),
 *     unless a device-close boundary (screen off, keyguard, shutdown, startup) occurred between them.
 *  6. Sessions are split at local midnight in [zone], so each belongs to exactly one day.
 */
object UsageSessionizer {

    const val MERGE_GAP_MILLIS = 2_000L

    fun sessionize(events: List<RawUsageEvent>, windowStart: Long, windowEnd: Long, zone: ZoneId): List<UsageSession> {
        val sorted = events
            .filter { it.timestampMillis in windowStart..windowEnd }
            .sortedBy { it.timestampMillis }
        val intervals = buildIntervals(sorted, windowStart, windowEnd)
        return mergeClose(intervals)
            .mapNotNull { it.clip(windowStart, windowEnd) }
            .flatMap { it.splitAtMidnights(zone) }
            .sortedWith(compareBy({ it.startMillis }, { it.packageName }))
    }

    private data class Interval(val packageName: String, val start: Long, val end: Long, val deviceEra: Int = 0) {
        fun clip(from: Long, to: Long): Interval? {
            val s = maxOf(start, from)
            val e = minOf(end, to)
            return if (e > s) copy(start = s, end = e) else null
        }

        fun splitAtMidnights(zone: ZoneId): List<UsageSession> {
            val result = mutableListOf<UsageSession>()
            var s = start
            var day = dayOf(s, zone)
            while (true) {
                val nextMidnight = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                if (end <= nextMidnight) {
                    result += UsageSession(packageName, s, end, day)
                    return result
                }
                if (nextMidnight > s) result += UsageSession(packageName, s, nextMidnight, day)
                s = nextMidnight
                day = day.plusDays(1)
            }
        }
    }

    private class OpenSession(val start: Long, val deviceEra: Int) {
        val activities = mutableSetOf<String?>()
    }

    private fun buildIntervals(sorted: List<RawUsageEvent>, windowStart: Long, windowEnd: Long): List<Interval> {
        // Infer initial screen/keyguard state before the first power event when windowStart starts mid-state,
        // defaulting to interactive & unlocked when the window has no screen/keyguard events.
        val initialScreenInteractive = firstTypeBeforePowerEvent(
            sorted,
            RawEventType.SCREEN_INTERACTIVE,
            RawEventType.SCREEN_NON_INTERACTIVE,
        ) != RawEventType.SCREEN_INTERACTIVE
        val initialKeyguardShown = firstTypeBeforePowerEvent(
            sorted,
            RawEventType.KEYGUARD_HIDDEN,
            RawEventType.KEYGUARD_SHOWN,
        ) == RawEventType.KEYGUARD_HIDDEN
        val builder = IntervalBuilder(windowStart, initialScreenInteractive, initialKeyguardShown)
        sorted.forEach(builder::onEvent)
        return builder.finish(windowEnd) // Rule 4
    }

    private fun firstTypeBeforePowerEvent(
        sorted: List<RawUsageEvent>,
        first: RawEventType,
        second: RawEventType,
    ): RawEventType? = sorted.firstOrNull {
        it.type == first ||
            it.type == second ||
            it.type == RawEventType.DEVICE_SHUTDOWN ||
            it.type == RawEventType.DEVICE_STARTUP
    }?.type

    /** The state machine of rules 1–4, one method per kind of event. */
    private class IntervalBuilder(
        private val windowStart: Long,
        initialScreenInteractive: Boolean,
        initialKeyguardShown: Boolean,
    ) {
        private val open = LinkedHashMap<String, OpenSession>()
        private val seenPackages = HashSet<String>()
        private val result = mutableListOf<Interval>()
        private var firstDeviceCloseAt: Long? = null
        private var deviceEra = 0
        private var screenInteractive = initialScreenInteractive
        private var keyguardShown = initialKeyguardShown

        fun onEvent(e: RawUsageEvent) {
            when (e.type) {
                RawEventType.ACTIVITY_RESUMED -> if (e.packageName.isNotEmpty()) onResumed(e)

                RawEventType.ACTIVITY_PAUSED, RawEventType.ACTIVITY_STOPPED ->
                    if (e.packageName.isNotEmpty()) onPausedOrStopped(e)

                RawEventType.SCREEN_NON_INTERACTIVE -> {
                    screenInteractive = false
                    onDeviceClosed(e.timestampMillis)
                }

                RawEventType.KEYGUARD_SHOWN -> {
                    keyguardShown = true
                    onDeviceClosed(e.timestampMillis)
                }

                RawEventType.DEVICE_SHUTDOWN, RawEventType.DEVICE_STARTUP -> onDeviceClosed(e.timestampMillis)

                RawEventType.SCREEN_INTERACTIVE -> screenInteractive = true

                RawEventType.KEYGUARD_HIDDEN -> keyguardShown = false
            }
        }

        fun finish(windowEnd: Long): List<Interval> {
            closeAll(windowEnd)
            return result
        }

        // Rule 1 + Rule 2: in the foreground only while interactive and unlocked; still record seenPackages when
        // suppressed so a later PAUSE/STOP cannot trigger Rule 3 as an orphan from windowStart.
        private fun onResumed(e: RawUsageEvent) {
            seenPackages += e.packageName
            if (screenInteractive && !keyguardShown) {
                open.getOrPut(e.packageName) { OpenSession(e.timestampMillis, deviceEra) }.activities += e.className
            }
        }

        private fun onPausedOrStopped(e: RawUsageEvent) {
            val session = open[e.packageName]
            when {
                session != null -> {
                    session.activities -= e.className
                    if (session.activities.isEmpty()) close(e.packageName, e.timestampMillis)
                }

                // Rule 3: first event of this package is a pause -> it was in front when the window started.
                seenPackages.add(e.packageName) -> {
                    val end = minOf(e.timestampMillis, firstDeviceCloseAt ?: e.timestampMillis)
                    if (end > windowStart) result += Interval(e.packageName, windowStart, end, deviceEra = 0)
                }
            }
        }

        // Rule 2: screen off / keyguard / shutdown / startup close everything, and advance deviceEra so sessions
        // before and after a device-close boundary never merge even when separated by <= MERGE_GAP_MILLIS.
        private fun onDeviceClosed(at: Long) {
            closeAll(at)
            if (firstDeviceCloseAt == null) firstDeviceCloseAt = at
            deviceEra++
        }

        private fun close(pkg: String, at: Long) {
            val session = open.remove(pkg) ?: return
            if (at > session.start) result += Interval(pkg, session.start, at, session.deviceEra)
        }

        private fun closeAll(at: Long) = open.keys.toList().forEach { close(it, at) }
    }

    private fun mergeClose(intervals: List<Interval>): List<Interval> =
        intervals.groupBy { it.packageName }.flatMap { (_, list) ->
            val sorted = list.sortedBy { it.start }
            val merged = mutableListOf<Interval>()
            for (i in sorted) {
                val last = merged.lastOrNull()
                if (last != null && last.deviceEra == i.deviceEra && i.start - last.end <= MERGE_GAP_MILLIS) {
                    merged[merged.lastIndex] = last.copy(end = maxOf(last.end, i.end))
                } else {
                    merged += i
                }
            }
            merged
        }

    private fun dayOf(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
}
