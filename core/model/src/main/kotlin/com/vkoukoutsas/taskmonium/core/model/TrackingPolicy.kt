package com.vkoukoutsas.taskmonium.core.model

/** DNT-01 (ADR-0014): how an app is tracked when the user stopped detailed tracking of it. */
enum class TrackingMode {
    /** Only foreground time per day is kept; it shows under Other. */
    DAILY_TOTALS,

    /** Nothing is stored while this lasts. */
    EXCLUDE,

    /** Tracked again since [TrackingPolicy.effectiveMs]; kept so no earlier detail comes back. */
    TRACKED,
}

data class TrackingPolicy(val packageName: String, val mode: TrackingMode, val effectiveMs: Long) {
    /** Listed under Settings › Not tracked apps. */
    val isNotTracked: Boolean get() = mode != TrackingMode.TRACKED
}
