package com.vkoukoutsas.taskmonium.core.model

import java.time.LocalDate

/** DNT-08: one kept daily total of an app whose detail is no longer stored (its recorded day). */
data class RetainedDailyTotal(
    val packageName: String,
    val day: LocalDate,
    val foregroundMillis: Long,
    /** The label the phone has for it now; null when it is not installed. */
    val label: String? = null,
)

/** One app's part of [OtherUsage]. */
data class OtherAppTotal(val packageName: String, val label: String?, val foregroundMillis: Long) {
    val displayName: String get() = label ?: packageName
}

/**
 * DNT-08 / DNT-10: "Other", the kept daily totals of apps whose detail is no longer stored. Whole recorded days only:
 * no sessions, no opens, no hours. [isApproximate] for rolling 24 h / 48 h, where whole days only approximate the
 * window.
 */
data class OtherUsage(
    val totalMillis: Long,
    /** Most used first. */
    val apps: List<OtherAppTotal>,
    val isApproximate: Boolean = false,
    /** Per recorded day, for day and month bars. */
    val byDay: Map<LocalDate, Long> = emptyMap(),
) {
    val isEmpty: Boolean get() = totalMillis <= 0

    companion object {
        val NONE = OtherUsage(0, emptyList())

        /**
         * Package name of the stand-in row that carries Other into total-time goals; never a real package (it has a
         * colon), so app goals never match it, and it has no category.
         */
        const val PACKAGE = "taskmonium:other"

        fun of(totals: List<RetainedDailyTotal>, isApproximate: Boolean = false): OtherUsage {
            if (totals.isEmpty()) return NONE.copy(isApproximate = isApproximate)
            val apps = totals.groupBy { it.packageName }.map { (pkg, rows) ->
                OtherAppTotal(pkg, rows.firstNotNullOfOrNull { it.label }, rows.sumOf { it.foregroundMillis })
            }.sortedWith(compareByDescending<OtherAppTotal> { it.foregroundMillis }.thenBy { it.packageName })
            return OtherUsage(
                totalMillis = apps.sumOf { it.foregroundMillis },
                apps = apps,
                isApproximate = isApproximate,
                byDay = totals.groupBy { it.day }.mapValues { (_, rows) -> rows.sumOf { it.foregroundMillis } },
            )
        }
    }
}
