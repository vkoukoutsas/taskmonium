package com.vkoukoutsas.taskmonium.core.database.model

/** Result rows of aggregate queries (not tables). Column aliases in the SQL must match the property names. */

data class AppDayUsageRow(
    val packageName: String,
    val foregroundMs: Long,
    val sessionCount: Int,
    val lastUsedMs: Long,
    // From LEFT JOIN apps: null when metadata hasn't been resolved yet.
    val label: String?,
    val systemCategory: String?,
    val isInstalled: Boolean?,
    val categoryId: Long?,
    val isExcluded: Boolean,
)

/** Clipped total of a `[from, to)` range; [longestMs] is the longest (clipped) session. */
data class RangeTotalRow(val foregroundMs: Long, val sessionCount: Int, val longestMs: Long)

/** First and last recorded day (epoch days); both null when there are no sessions. */
data class DayBoundsRow(val firstDay: Long?, val lastDay: Long?)
