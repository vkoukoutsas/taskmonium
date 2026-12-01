package com.vkoukoutsas.taskmonium.core.testing.repository

import com.vkoukoutsas.taskmonium.core.data.repository.GoalEntryRepository
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.GoalEntry
import com.vkoukoutsas.taskmonium.core.model.GoalTotal
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.time.LocalDate

/** In-memory fake of the CUS-03 entries, with the real repository's rules (positive amounts, newest = last logged). */
class TestGoalEntryRepository : GoalEntryRepository {
    private val entries = MutableStateFlow<List<GoalEntry>>(emptyList())
    private var next = 1

    fun current(): List<GoalEntry> = entries.value

    override fun observeTotals(window: DateWindow): Flow<Map<String, GoalTotal>> = entries.map { list ->
        list.filter { it.day in window }
            .groupBy { it.ruleUid }
            .mapValues { (_, group) -> GoalTotal(group.sumOf { it.amount.toLong() }, group.maxOf { it.day }) }
    }

    override fun observeEntries(ruleUid: String, window: DateWindow): Flow<List<GoalEntry>> = entries.map { list ->
        list.filter { it.ruleUid == ruleUid && it.day in window }
            .sortedWith(compareByDescending<GoalEntry> { it.day }.thenByDescending { it.loggedAtMillis })
    }

    override suspend fun log(
        ruleUid: String,
        day: LocalDate,
        amount: Int,
        loggedAtMillis: Long,
        note: String?,
    ): GoalEntry {
        require(amount > 0)
        val entry = GoalEntry("e-${next++}", ruleUid, day, loggedAtMillis, amount, note)
        entries.update { it + entry }
        return entry
    }

    override suspend fun removeLatest(ruleUid: String, window: DateWindow): GoalEntry? {
        val latest = entries.value.filter { it.ruleUid == ruleUid && it.day in window }
            .maxByOrNull { it.loggedAtMillis }
        latest?.let { entry -> entries.update { list -> list - entry } }
        return latest
    }

    override suspend fun delete(entryUid: String) = entries.update { list -> list.filterNot { it.uid == entryUid } }

    override suspend fun setDayTotal(ruleUid: String, day: LocalDate, total: Int, loggedAtMillis: Long) {
        entries.update { list -> list.filterNot { it.ruleUid == ruleUid && it.day == day } }
        if (total > 0) log(ruleUid, day, total, loggedAtMillis)
    }

    override suspend fun countEntries(ruleUid: String): Int = entries.value.count { it.ruleUid == ruleUid }
}
