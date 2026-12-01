package com.vkoukoutsas.taskmonium.core.data.repository

import com.vkoukoutsas.taskmonium.core.data.mapping.toEntity
import com.vkoukoutsas.taskmonium.core.data.mapping.toGoalEntry
import com.vkoukoutsas.taskmonium.core.database.dao.GoalEntryDao
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.GoalEntry
import com.vkoukoutsas.taskmonium.core.model.GoalTotal
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

/** CUS-03: what the user logs by hand for custom goals. Entries count for a local day. */
interface GoalEntryRepository {
    /** Per goal uid: the sum of its entries in [window] and the last day with one. Goals without entries are absent. */
    fun observeTotals(window: DateWindow): Flow<Map<String, GoalTotal>>

    /** A goal's entries in [window], newest first. */
    fun observeEntries(ruleUid: String, window: DateWindow): Flow<List<GoalEntry>>

    /** Adds [amount] (> 0) for [day]; returns the entry (for undo). */
    suspend fun log(ruleUid: String, day: LocalDate, amount: Int, loggedAtMillis: Long, note: String? = null): GoalEntry

    /** Removes the newest entry of the goal in [window] ("−", unchecking); returns it, or null if there was none. */
    suspend fun removeLatest(ruleUid: String, window: DateWindow): GoalEntry?

    suspend fun delete(entryUid: String)

    /** "Set amount": [day]'s entries become one entry of [total] (0 = none). */
    suspend fun setDayTotal(ruleUid: String, day: LocalDate, total: Int, loggedAtMillis: Long)

    /** How many entries a goal has: named in the delete confirmation (D8). */
    suspend fun countEntries(ruleUid: String): Int
}

internal class DefaultGoalEntryRepository @Inject constructor(private val dao: GoalEntryDao) : GoalEntryRepository {
    override fun observeTotals(window: DateWindow): Flow<Map<String, GoalTotal>> =
        dao.observeTotals(window.first.toEpochDay(), window.last.toEpochDay()).map { rows ->
            rows.associate { it.ruleUid to GoalTotal(it.total, LocalDate.ofEpochDay(it.lastDay)) }
        }

    override fun observeEntries(ruleUid: String, window: DateWindow): Flow<List<GoalEntry>> =
        dao.observeEntries(ruleUid, window.first.toEpochDay(), window.last.toEpochDay())
            .map { list -> list.map { it.toGoalEntry() } }

    override suspend fun log(
        ruleUid: String,
        day: LocalDate,
        amount: Int,
        loggedAtMillis: Long,
        note: String?,
    ): GoalEntry {
        require(amount > 0) { "Amount must be positive: $amount" }
        val entry = GoalEntry(UUID.randomUUID().toString(), ruleUid, day, loggedAtMillis, amount, note)
        dao.insert(entry.toEntity())
        return entry
    }

    override suspend fun removeLatest(ruleUid: String, window: DateWindow): GoalEntry? =
        dao.latest(ruleUid, window.first.toEpochDay(), window.last.toEpochDay())?.also { dao.delete(it.uid) }
            ?.toGoalEntry()

    override suspend fun delete(entryUid: String) = dao.delete(entryUid)

    override suspend fun setDayTotal(ruleUid: String, day: LocalDate, total: Int, loggedAtMillis: Long) {
        require(total >= 0) { "Total must not be negative: $total" }
        val entry = if (total > 0) {
            GoalEntry(UUID.randomUUID().toString(), ruleUid, day, loggedAtMillis, total).toEntity()
        } else {
            null
        }
        dao.replaceDay(ruleUid, day.toEpochDay(), entry)
    }

    override suspend fun countEntries(ruleUid: String): Int = dao.count(ruleUid)
}
