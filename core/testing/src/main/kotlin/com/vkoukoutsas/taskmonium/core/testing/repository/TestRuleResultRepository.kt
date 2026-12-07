package com.vkoukoutsas.taskmonium.core.testing.repository

import com.vkoukoutsas.taskmonium.core.data.repository.RuleResultRepository
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.ResultUnit
import com.vkoukoutsas.taskmonium.core.model.RuleResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** In-memory [RuleResultRepository], keyed like the table: (goal, unit, window start). */
class TestRuleResultRepository : RuleResultRepository {
    private val rows = MutableStateFlow<Map<Triple<String, ResultUnit, LocalDate>, RuleResult>>(emptyMap())
    private val cursor = MutableStateFlow<LocalDate?>(null)

    /** Every store() call's days, for asserting on batches and resumes. */
    val storedThrough = mutableListOf<LocalDate>()

    override val finalThroughDay: Flow<LocalDate?> = cursor

    override suspend fun store(results: List<RuleResult>, throughDay: LocalDate, replace: Boolean) {
        val next = rows.value.toMutableMap()
        results.forEach { result ->
            val key = Triple(result.ruleUid, result.unit, result.window.first)
            if (replace || key !in next) next[key] = result
        }
        rows.value = next
        storedThrough += throughDay
        if (cursor.value?.isBefore(throughDay) != false) cursor.value = throughDay
    }

    override suspend fun resetCursor() {
        cursor.value = null
    }

    fun setCursor(day: LocalDate?) {
        cursor.value = day
    }

    override fun observe(ruleUid: String, unit: ResultUnit, window: DateWindow): Flow<List<RuleResult>> =
        rows.map { all ->
            all.values.filter { it.ruleUid == ruleUid && it.unit == unit && it.window.first in window }
                .sortedBy { it.window.first }
        }

    override fun observeEnding(unit: ResultUnit, window: DateWindow): Flow<List<RuleResult>> = rows.map { all ->
        all.values.filter { it.unit == unit && it.window.last in window }
            .sortedWith(compareBy({ it.ruleUid }, { it.window.first }))
    }

    override suspend fun all(): List<RuleResult> =
        rows.value.values.sortedWith(compareBy({ it.ruleUid }, { it.unit }, { it.window.first }))
}
