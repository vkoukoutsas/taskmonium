package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Schema v12 (ACH-01): an achievement, earned once and never taken back (A1). Unique per kind, goal, scope and
 * threshold; "none" is stored as an empty string in [ruleUid] and [scopeRef] (not NULL), so the unique index holds.
 * No foreign key: names are copied, so achievements outlive a deleted goal, category or group.
 */
@Entity(
    tableName = "achievements",
    indices = [
        Index(
            value = ["kind", "rule_uid", "scope", "scope_ref", "threshold"],
            name = "index_achievements_key",
            unique = true,
        ),
    ],
)
data class AchievementEntity(
    @PrimaryKey val uid: String,
    /** COMPLETIONS | PERFECT_DAYS | PERFECT_WEEKS | PERFECT_MONTHS | PERFECT_RUN | STREAK. */
    val kind: String,
    /** The goal for COMPLETIONS and STREAK; empty otherwise. */
    @ColumnInfo(name = "rule_uid") val ruleUid: String,
    @ColumnInfo(name = "rule_name") val ruleName: String?,
    /** RULE | SCREEN_TIME | FITNESS | PERSONAL | COMBINED | CATEGORY | GROUP | TOTAL. */
    val scope: String,
    /** Category id or group uid for CATEGORY / GROUP; empty otherwise. */
    @ColumnInfo(name = "scope_ref") val scopeRef: String,
    @ColumnInfo(name = "scope_name") val scopeName: String?,
    val threshold: Int,
    @ColumnInfo(name = "earned_day") val earnedDay: Long,
    @ColumnInfo(name = "earned_at_ms") val earnedAtMs: Long,
    /** FINAL | BACKFILL | RECALC: how the result that earned it was made. */
    val source: String,
    /** ACH-04: shown or notified already, so it is celebrated once. */
    val celebrated: Boolean,
)
