package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.data.repository.RuleResultRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.GoalHistory
import com.vkoukoutsas.taskmonium.core.model.MonthCalendar
import com.vkoukoutsas.taskmonium.core.model.ResultUnit
import com.vkoukoutsas.taskmonium.core.model.Streaks
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject

/** GOAL-03 / CUS-11 / RANGE-10: a goal's streaks, recent windows and days, from stored results (never recomputed). */
class ObserveGoalHistoryUseCase @Inject constructor(
    private val results: RuleResultRepository,
    private val userData: UserDataRepository,
) {
    operator fun invoke(ruleUid: String): Flow<GoalHistory> = combine(
        results.observe(ruleUid, ResultUnit.PERIOD, ALL_TIME),
        results.observe(ruleUid, ResultUnit.DAY, ALL_TIME),
        userData.userPreferences.map { it.weekStart.weekFields(Locale.getDefault()) }.distinctUntilChanged(),
    ) { stored, dayUnits, weekFields ->
        val history = Streaks.history(stored)
        // RANGE-10: a repeat goal has no one-day windows; its DAY results fill the month calendar instead.
        val days = history.days.ifEmpty { MonthCalendar.dayUnitMarks(dayUnits) }
        history.copy(weekFields = weekFields, days = days)
    }

    private companion object {
        val ALL_TIME = DateWindow(LocalDate.of(1970, 1, 1), LocalDate.of(2999, 12, 31))
    }
}
