package com.vkoukoutsas.taskmonium.core.data.mapping

import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.database.model.DayTotalRow
import com.vkoukoutsas.taskmonium.core.database.model.MonthTotalRow
import com.vkoukoutsas.taskmonium.core.database.model.RangeTotalRow
import com.vkoukoutsas.taskmonium.core.model.DayTotal
import com.vkoukoutsas.taskmonium.core.model.MonthTotal
import com.vkoukoutsas.taskmonium.core.model.RangeTotal
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import java.time.LocalDate
import java.time.YearMonth

/** Sessions and aggregate rows (day / month / range totals) → model. */

internal fun DayTotalRow.toDayTotal() = DayTotal(LocalDate.ofEpochDay(dayEpoch), foregroundMs, sessionCount)

internal fun MonthTotalRow.toMonthTotal() = MonthTotal(YearMonth.of(year, month), foregroundMs, sessionCount)

internal fun RangeTotalRow.toRangeTotal() = RangeTotal(foregroundMs, sessionCount, longestMs)

internal fun UsageSessionEntity.toUsageSession() =
    UsageSession(packageName, startMillis, endMillis, LocalDate.ofEpochDay(dayEpoch))
