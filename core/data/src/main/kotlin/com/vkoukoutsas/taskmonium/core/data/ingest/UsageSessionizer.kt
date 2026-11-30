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
 *  5. Same-package sessions separated by <= [MERGE_GAP_MILLIS] are merged (activity switches inside one app).
 *  6. Sessions are split at local midnight in [zone], so each belongs to exactly one day.
 */
object UsageSessionizer {

    const val MERGE_GAP_MILLIS = 2_000L

    fun sessionize(
        events: List<RawUsageEvent>,
        windowStart: Long,
        windowEnd: Long,
        zone: ZoneId,
    ): List<UsageSession> {
        val intervals = buildIntervals(events.sortedBy { it.timestampMillis }, windowStart, windowEnd)
        return merge(intervals)
            .mapNotNull { it.clip(windowStart, windowEnd) }
            .flatMap { it.splitAtMidnights(zone) }
            .sortedWith(compareBy({ it.startMillis }, { it.packageName }))
    }

    private data class Interval(val packageName: String, val start: Long, val end: Long) {
        fun clip(from: Long, to: Long): Interval? {
            val s = maxOf(start, from)
            val e = minOf(end, to)
            return if (e > s) Interval(packageName, s, e) else null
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

    private class OpenSession(val start: Long) {
        val activities = mutableSetOf<String?>()
    }

    private fun buildIntervals(sorted: List<RawUsageEvent>, windowStart: Long, windowEnd: Long): List<Interval> {
        val open = LinkedHashMap<String, OpenSession>()
        val seenPackages = HashSet<String>()
        val result = mutableListOf<Interval>()
        var firstDeviceCloseAt: Long? = null

        fun close(pkg: String, at: Long) {
            val session = open.remove(pkg) ?: return
            if (at > session.start) result += Interval(pkg, session.start, at)
        }

        fun closeAll(at: Long) = open.keys.toList().forEach { close(it, at) }

        for (e in sorted) {
            when (e.type) {
                RawEventType.ACTIVITY_RESUMED -> {
                    if (e.packageName.isEmpty()) continue
                    open.getOrPut(e.packageName) { OpenSession(e.timestampMillis) }.activities += e.className
                    seenPackages += e.packageName
                }

                RawEventType.ACTIVITY_PAUSED, RawEventType.ACTIVITY_STOPPED -> {
                    if (e.packageName.isEmpty()) continue
                    val session = open[e.packageName]
                    if (session == null) {
                        if (seenPackages.add(e.packageName)) {
                            // Rule 3: already in the foreground when the window started.
                            val end = minOf(e.timestampMillis, firstDeviceCloseAt ?: e.timestampMillis)
                            if (end > windowStart) result += Interval(e.packageName, windowStart, end)
                        }
                    } else {
                        session.activities -= e.className
                        if (session.activities.isEmpty()) close(e.packageName, e.timestampMillis)
                    }
                }

                RawEventType.SCREEN_NON_INTERACTIVE,
                RawEventType.KEYGUARD_SHOWN,
                RawEventType.DEVICE_SHUTDOWN,
                RawEventType.DEVICE_STARTUP,
                -> {
                    closeAll(e.timestampMillis)
                    if (firstDeviceCloseAt == null) firstDeviceCloseAt = e.timestampMillis
                }

                RawEventType.SCREEN_INTERACTIVE, RawEventType.KEYGUARD_HIDDEN -> Unit
            }
        }
        closeAll(windowEnd) // Rule 4
        return result
    }

    private fun merge(intervals: List<Interval>): List<Interval> =
        intervals.groupBy { it.packageName }.flatMap { (_, list) ->
            val sorted = list.sortedBy { it.start }
            val merged = mutableListOf<Interval>()
            for (i in sorted) {
                val last = merged.lastOrNull()
                if (last != null && i.start - last.end <= MERGE_GAP_MILLIS) {
                    merged[merged.lastIndex] = last.copy(end = maxOf(last.end, i.end))
                } else {
                    merged += i
                }
            }
            merged
        }

    private fun dayOf(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
}
