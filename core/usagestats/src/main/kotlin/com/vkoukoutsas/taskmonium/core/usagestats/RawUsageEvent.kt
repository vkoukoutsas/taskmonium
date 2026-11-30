package com.vkoukoutsas.taskmonium.core.usagestats

/**
 * A platform-free copy of android.app.usage.UsageEvents.Event with only what sessionization needs.
 * Keeping it a plain data class lets the sessionizer be unit-tested on the JVM with hand-written event logs.
 */
data class RawUsageEvent(
    val timestampMillis: Long,
    val type: RawEventType,
    /** Empty for device-wide events (screen/keyguard/shutdown). */
    val packageName: String = "",
    /** Activity class; one package may have several activities resumed/paused in a row. */
    val className: String? = null,
)

enum class RawEventType {
    /** UsageEvents.Event.ACTIVITY_RESUMED (formerly MOVE_TO_FOREGROUND). */
    ACTIVITY_RESUMED,

    /** UsageEvents.Event.ACTIVITY_PAUSED (formerly MOVE_TO_BACKGROUND). */
    ACTIVITY_PAUSED,

    /** UsageEvents.Event.ACTIVITY_STOPPED. Normally follows PAUSED; treated as PAUSED if PAUSED was missed. */
    ACTIVITY_STOPPED,

    SCREEN_INTERACTIVE,
    SCREEN_NON_INTERACTIVE,
    KEYGUARD_SHOWN,
    KEYGUARD_HIDDEN,
    DEVICE_SHUTDOWN,
    DEVICE_STARTUP,
}
