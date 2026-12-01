package com.vkoukoutsas.taskmonium.core.data.mapping

import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.database.model.RangeTotalRow
import com.vkoukoutsas.taskmonium.core.model.RangeTotal
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import java.time.LocalDate

/** Sessions and range totals → model. */

internal fun RangeTotalRow.toRangeTotal() = RangeTotal(foregroundMs, sessionCount, longestMs)

internal fun UsageSessionEntity.toUsageSession() =
    UsageSession(packageName, startMillis, endMillis, LocalDate.ofEpochDay(dayEpoch))
