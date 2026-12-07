package com.vkoukoutsas.taskmonium.core.usagestats

import android.app.usage.UsageEvents
import android.app.usage.UsageEventsQuery
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Raw foreground/screen events from the OS, in chronological order. */
interface UsageEventsDataSource {
    /**
     * Events with `fromMillis <= timestamp < toMillis`.
     * Returns an EMPTY list (not an error) when usage access is not granted: the OS gives us nothing then.
     * The OS keeps raw events only for a few days (see docs/USAGE_TRACKING.md#retention), so callers must
     * ingest regularly (core:work schedules that).
     */
    suspend fun events(fromMillis: Long, toMillis: Long): List<RawUsageEvent>
}

internal class SystemUsageEventsDataSource @Inject constructor(
    @ApplicationContext private val context: Context,
    @Dispatcher(AppDispatchers.IO) private val ioDispatcher: CoroutineDispatcher,
) : UsageEventsDataSource {

    private val usageStatsManager = context.getSystemService(UsageStatsManager::class.java)

    override suspend fun events(fromMillis: Long, toMillis: Long): List<RawUsageEvent> = withContext(ioDispatcher) {
        val events = query(fromMillis, toMillis) ?: return@withContext emptyList()
        val result = ArrayList<RawUsageEvent>(512)
        val event = UsageEvents.Event() // reused: getNextEvent copies into it
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val type = event.eventType.toRawType() ?: continue
            result += RawUsageEvent(
                timestampMillis = event.timeStamp,
                type = type,
                packageName = event.packageName.orEmpty(),
                className = event.className,
            )
        }
        result
    }

    /**
     * TRK-08 (A-TRK-08): on Android 15+ the OS filters to [RAW_EVENT_TYPES], so far fewer events cross the binder
     * (configuration changes and notifications are most of the log). Same events either way: unknown types are still
     * skipped below. A filter the OS refuses falls back to the full log.
     */
    private fun query(fromMillis: Long, toMillis: Long): UsageEvents? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val filtered = try {
                usageStatsManager.queryEvents(
                    UsageEventsQuery.Builder(fromMillis, toMillis).setEventTypes(*RAW_EVENT_TYPES).build(),
                )
            } catch (_: IllegalArgumentException) {
                null
            }
            if (filtered != null) return filtered
        }
        return usageStatsManager.queryEvents(fromMillis, toMillis)
    }
}

/** TRK-08: the OS event types ingestion reads (every one [toRawType] knows). */
internal val RAW_EVENT_TYPES = intArrayOf(
    UsageEvents.Event.ACTIVITY_RESUMED,
    UsageEvents.Event.ACTIVITY_PAUSED,
    UsageEvents.Event.ACTIVITY_STOPPED,
    UsageEvents.Event.SCREEN_INTERACTIVE,
    UsageEvents.Event.SCREEN_NON_INTERACTIVE,
    UsageEvents.Event.KEYGUARD_SHOWN,
    UsageEvents.Event.KEYGUARD_HIDDEN,
    UsageEvents.Event.DEVICE_SHUTDOWN,
    UsageEvents.Event.DEVICE_STARTUP,
)
internal fun Int.toRawType(): RawEventType? = when (this) {
    UsageEvents.Event.ACTIVITY_RESUMED -> RawEventType.ACTIVITY_RESUMED
    UsageEvents.Event.ACTIVITY_PAUSED -> RawEventType.ACTIVITY_PAUSED
    UsageEvents.Event.ACTIVITY_STOPPED -> RawEventType.ACTIVITY_STOPPED
    UsageEvents.Event.SCREEN_INTERACTIVE -> RawEventType.SCREEN_INTERACTIVE
    UsageEvents.Event.SCREEN_NON_INTERACTIVE -> RawEventType.SCREEN_NON_INTERACTIVE
    UsageEvents.Event.KEYGUARD_SHOWN -> RawEventType.KEYGUARD_SHOWN
    UsageEvents.Event.KEYGUARD_HIDDEN -> RawEventType.KEYGUARD_HIDDEN
    UsageEvents.Event.DEVICE_SHUTDOWN -> RawEventType.DEVICE_SHUTDOWN
    UsageEvents.Event.DEVICE_STARTUP -> RawEventType.DEVICE_STARTUP
    else -> null // configuration changes, notifications, shortcuts, standby buckets...: not needed
}
