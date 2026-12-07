package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.data.repository.RuleResultRepository
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.GoalHistory
import com.vkoukoutsas.taskmonium.core.model.ResultUnit
import com.vkoukoutsas.taskmonium.core.model.Streaks
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject

/** GOAL-03 / CUS-11: a goal's streaks and recent windows, from its stored results only (never recomputed). */
class ObserveGoalHistoryUseCase @Inject constructor(private val results: RuleResultRepository) {
    operator fun invoke(ruleUid: String): Flow<GoalHistory> =
        results.observe(ruleUid, ResultUnit.PERIOD, ALL_TIME).map(Streaks::history)

    private companion object {
        val ALL_TIME = DateWindow(LocalDate.of(1970, 1, 1), LocalDate.of(2999, 12, 31))
    }
}
