package com.vkoukoutsas.taskmonium.core.data.repository

import com.vkoukoutsas.taskmonium.core.database.dao.RuleResultDao
import com.vkoukoutsas.taskmonium.core.database.entity.RuleResultEntity
import com.vkoukoutsas.taskmonium.core.datastore.GoalResultsDataSource
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.ResultSource
import com.vkoukoutsas.taskmonium.core.model.ResultStatus
import com.vkoukoutsas.taskmonium.core.model.ResultUnit
import com.vkoukoutsas.taskmonium.core.model.RuleResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject

/**
 * GOAL-10: how each goal's windows ended, stored once they are final (GOAL-20). A stored result is never rewritten by
 * the daily run; only a recalculation (GOAL-19) replaces results ([storeRecalculated]).
 */
interface RuleResultRepository {
    /** The last day whose windows are final; null = goal history not worked out yet (GOAL-18). */
    val finalThroughDay: Flow<LocalDate?>

    /** REV-05: a recalculation (GOAL-19) started and hasn't reached its last day; the next run resumes it. */
    val recalculating: Flow<Boolean>

    /** Stores [results] (existing ones are kept), then moves the cursor forward to [throughDay]. */
    suspend fun store(results: List<RuleResult>, throughDay: LocalDate)

    /**
     * REV-05, a recalculation: the results of [ruleUids] whose window ends in `[fromDay, clearThrough]` become
     * [results] (stale windows go, in one transaction), then the cursor moves forward to [throughDay].
     */
    suspend fun storeRecalculated(
        results: List<RuleResult>,
        ruleUids: Set<String>,
        fromDay: LocalDate,
        throughDay: LocalDate,
        clearThrough: LocalDate = throughDay,
    )

    /** GOAL-19: forget the cursor, so the next run works out the whole history again. Results are kept until then. */
    suspend fun resetCursor()

    /**
     * GOAL-19 / REV-05: forget the cursor and mark a recalculation as running, in one step; runs replace results until
     * [finishRecalculation], also after the app was stopped half-way.
     */
    suspend fun startRecalculation()

    suspend fun finishRecalculation()

    /** Results of one goal whose window starts in [window], oldest first. */
    fun observe(ruleUid: String, unit: ResultUnit, window: DateWindow): Flow<List<RuleResult>>

    /** Every goal's results of [unit] whose window ends in [window]. */
    fun observeEnding(unit: ResultUnit, window: DateWindow): Flow<List<RuleResult>>

    suspend fun all(): List<RuleResult>
}

internal class DefaultRuleResultRepository @Inject constructor(
    private val dao: RuleResultDao,
    private val cursor: GoalResultsDataSource,
) : RuleResultRepository {
    override val finalThroughDay: Flow<LocalDate?> = cursor.finalThroughDay.map { it?.let(LocalDate::ofEpochDay) }

    override val recalculating: Flow<Boolean> = cursor.recalculating

    override suspend fun store(results: List<RuleResult>, throughDay: LocalDate) {
        val rows = results.map { it.toEntity() }
        if (rows.isNotEmpty()) dao.insertNew(rows)
        // Only forward, read and written in one edit: a late run never moves the cursor back or undoes a reset.
        cursor.advanceFinalThroughDay(throughDay.toEpochDay())
    }

    override suspend fun storeRecalculated(
        results: List<RuleResult>,
        ruleUids: Set<String>,
        fromDay: LocalDate,
        throughDay: LocalDate,
        clearThrough: LocalDate,
    ) {
        val rows = results.map { it.toEntity() }
        dao.replaceEnding(ruleUids.toList(), fromDay.toEpochDay(), clearThrough.toEpochDay(), rows)
        cursor.advanceFinalThroughDay(throughDay.toEpochDay())
    }

    override suspend fun resetCursor() = cursor.setFinalThroughDay(null)

    override suspend fun startRecalculation() = cursor.startRecalculation()

    override suspend fun finishRecalculation() = cursor.finishRecalculation()

    override fun observe(ruleUid: String, unit: ResultUnit, window: DateWindow): Flow<List<RuleResult>> =
        dao.observe(ruleUid, unit.name, window.first.toEpochDay(), window.last.toEpochDay())
            .map { rows -> rows.mapNotNull { it.toModel() } }

    override fun observeEnding(unit: ResultUnit, window: DateWindow): Flow<List<RuleResult>> =
        dao.observeEnding(unit.name, window.first.toEpochDay(), window.last.toEpochDay())
            .map { rows -> rows.mapNotNull { it.toModel() } }

    override suspend fun all(): List<RuleResult> = dao.all().mapNotNull { it.toModel() }
}

internal fun RuleResult.toEntity() = RuleResultEntity(
    ruleUid = ruleUid,
    unit = unit.name,
    windowStartDay = window.first.toEpochDay(),
    windowEndDay = window.last.toEpochDay(),
    status = status.name,
    amount = amount,
    target = target,
    metByPartUid = metByPartUid,
    definition = definition,
    source = source.name,
    computedAtMs = computedAtMs,
)

/** A row written by a newer app version (unknown status, unit or source) is skipped, not guessed. */
internal fun RuleResultEntity.toModel(): RuleResult? {
    val unit = ResultUnit.entries.firstOrNull { it.name == unit }
    val status = ResultStatus.entries.firstOrNull { it.name == status }
    val source = ResultSource.entries.firstOrNull { it.name == source }
    if (unit == null || status == null || source == null) return null
    return RuleResult(
        ruleUid = ruleUid,
        unit = unit,
        window = DateWindow(LocalDate.ofEpochDay(windowStartDay), LocalDate.ofEpochDay(windowEndDay)),
        status = status,
        amount = amount,
        target = target,
        metByPartUid = metByPartUid,
        definition = definition,
        source = source,
        computedAtMs = computedAtMs,
    )
}
