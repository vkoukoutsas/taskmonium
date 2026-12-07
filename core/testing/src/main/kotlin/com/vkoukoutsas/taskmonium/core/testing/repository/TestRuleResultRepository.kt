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
@Suppress("TooManyFunctions") // fakes the whole RuleResultRepository API plus setters
class TestRuleResultRepository : RuleResultRepository {
    private val rows = MutableStateFlow<Map<Triple<String, ResultUnit, LocalDate>, RuleResult>>(emptyMap())
    private val cursor = MutableStateFlow<LocalDate?>(null)

    /** Every store() call's days, for asserting on batches and resumes. */
    val storedThrough = mutableListOf<LocalDate>()

    private val recalc = MutableStateFlow(false)

    override val finalThroughDay: Flow<LocalDate?> = cursor

    override val recalculating: Flow<Boolean> = recalc

    override suspend fun store(results: List<RuleResult>, throughDay: LocalDate) {
        val next = rows.value.toMutableMap()
        results.forEach { result ->
            val key = Triple(result.ruleUid, result.unit, result.window.first)
            if (key !in next) next[key] = result
        }
        rows.value = next
        advance(throughDay)
    }

    override suspend fun storeRecalculated(
        results: List<RuleResult>,
        ruleUids: Set<String>,
        fromDay: LocalDate,
        throughDay: LocalDate,
        clearThrough: LocalDate,
    ) {
        val next = rows.value.filterValues { row ->
            row.ruleUid !in ruleUids || row.window.last.isBefore(fromDay) || row.window.last.isAfter(clearThrough)
        }.toMutableMap()
        results.forEach { result -> next[Triple(result.ruleUid, result.unit, result.window.first)] = result }
        rows.value = next
        advance(throughDay)
    }

    private fun advance(throughDay: LocalDate) {
        storedThrough += throughDay
        if (cursor.value?.isBefore(throughDay) != false) cursor.value = throughDay
    }

    override suspend fun resetCursor() {
        cursor.value = null
    }

    override suspend fun startRecalculation() {
        cursor.value = null
        recalc.value = true
    }

    override suspend fun finishRecalculation() {
        recalc.value = false
    }

    /** REV-05: as if a recalculation had been stopped half-way (or is cleared). */
    fun setRecalculating(running: Boolean) {
        recalc.value = running
    }

    /** Puts [result] in directly (e.g. a stale row from older settings), replacing one with the same key. */
    fun put(result: RuleResult) {
        rows.value = rows.value + (Triple(result.ruleUid, result.unit, result.window.first) to result)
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
