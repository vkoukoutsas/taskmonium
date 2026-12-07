package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index

/**
 * Schema v11 (GOAL-10): how one window of one goal ended, written once the window is final (GOAL-20) and never
 * recomputed except on request (GOAL-19). No foreign key: results outlive a deleted goal. Days are local epoch days,
 * inclusive; [amount] and [target] are in the metric's base unit (milliseconds, steps, sessions, the custom unit).
 */
@Entity(
    tableName = "rule_results",
    primaryKeys = ["rule_uid", "unit", "window_start_day"],
    indices = [Index(value = ["window_end_day"], name = "index_rule_results_day")],
)
data class RuleResultEntity(
    @ColumnInfo(name = "rule_uid") val ruleUid: String,
    /** PERIOD | DAY | WEEK. */
    val unit: String,
    @ColumnInfo(name = "window_start_day") val windowStartDay: Long,
    @ColumnInfo(name = "window_end_day") val windowEndDay: Long,
    /** MET | NOT_MET | RESPECTED | OVER | NO_DATA | PAUSED | INACTIVE. */
    val status: String,
    val amount: Long?,
    val target: Long?,
    @ColumnInfo(name = "met_by_part_uid") val metByPartUid: String?,
    /** JSON snapshot of the goal's definition when the result was made. */
    val definition: String,
    /** FINAL | BACKFILL | RECALC. */
    val source: String,
    @ColumnInfo(name = "computed_at_ms") val computedAtMs: Long,
)
