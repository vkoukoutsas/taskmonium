package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A daily goal or limit (GOAL epic). Schema v2 (GOAL-11): typed targets instead of one text value.
 *  - target_type APP      -> target_package
 *  - target_type CATEGORY -> target_category_id (FK; NULL only for a disabled draft whose category was deleted, CAT-07)
 *  - target_type TOTAL    -> neither
 *  - target_type FITNESS  -> metric + optional target_activity (schema v4, FIT-12)
 *  - target_type CUSTOM   -> custom_kind, custom_unit, custom_step, icon; name in target_label (schema v5, CUS-02);
 *    period_type ONCE uses period_start and an optional period_end (the due day)
 *  - target_type COMBINED -> its parts in `rule_parts` (schema v10, CMB-01); amount is always 100 (percent)
 * active_days_mask: bit 0 = Monday ... bit 6 = Sunday (java.time.DayOfWeek.ordinal).
 * The ON DELETE SET NULL is a safety net: CategoryDao.deleteWithRules disables or deletes the rules first, in the same
 * transaction, so no enabled rule is ever left without a target.
 */
@Entity(
    tableName = "usage_rules",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["target_category_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("target_category_id"), Index("target_package"), Index(value = ["uid"], unique = true)],
)
data class UsageRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Stable identity across edits, export and restore (GOAL-10 results, DATA-06). */
    val uid: String,
    @ColumnInfo(name = "target_type") val targetType: String,
    @ColumnInfo(name = "target_package") val targetPackage: String? = null,
    @ColumnInfo(name = "target_category_id") val targetCategoryId: Long? = null,
    /** The target's name when last saved; shown for an uninstalled app or a deleted category's draft. */
    @ColumnInfo(name = "target_label") val targetLabel: String? = null,
    /** RuleType name: LIMIT | MAX_GOAL | MIN_GOAL. */
    val type: String,
    @ColumnInfo(name = "minutes_per_day") val minutesPerDay: Int,
    @ColumnInfo(name = "active_days_mask") val activeDaysMask: Int = 0b1111111,
    val enabled: Boolean = true,
    /** Schema v3: DAY | WEEK | MONTH | CUSTOM. minutes_per_day is the amount for the whole period. */
    @ColumnInfo(name = "period_type", defaultValue = "DAY") val periodType: String = "DAY",
    /** CUSTOM only: first and last day (epoch days, inclusive). */
    @ColumnInfo(name = "period_start") val periodStart: Long? = null,
    @ColumnInfo(name = "period_end") val periodEnd: Long? = null,
    /**
     * Schema v4 (FIT-12): RuleMetric name: SCREEN_TIME (every older rule), STEPS, ACTIVITY_MINUTES, ACTIVITY_SESSIONS.
     * minutes_per_day then holds the amount in that metric's unit (steps, minutes or sessions).
     */
    @ColumnInfo(defaultValue = "SCREEN_TIME") val metric: String = "SCREEN_TIME",
    /** FITNESS rules: ActivityGroup name (WALKING_HIKING, CYCLING) or NULL = any tracked activity. */
    @ColumnInfo(name = "target_activity") val targetActivity: String? = null,
    /** Schema v5 (CUS-02), target_type CUSTOM: CHECK | AMOUNT. The goal's name is target_label. */
    @ColumnInfo(name = "custom_kind") val customKind: String? = null,
    @ColumnInfo(name = "custom_unit") val customUnit: String? = null,
    @ColumnInfo(name = "custom_step", defaultValue = "1") val customStep: Int = 1,
    /** An emoji for a custom goal. */
    val icon: String? = null,
    /** Minute of the day for the reminder; NULL = random in the shared window. */
    @ColumnInfo(name = "reminder_minute") val reminderMinute: Int? = null,
    /** Epoch millis when archived; NULL = active. */
    @ColumnInfo(name = "archived_at") val archivedAt: Long? = null,
    /** Schema v10 (CMB-01): made inside a combined goal; no tile or reminder of its own, deleted with it. */
    @ColumnInfo(name = "part_only", defaultValue = "0") val partOnly: Boolean = false,
    /** Schema v11 (CMB-07): DAY or WEEK, counted [repeatCount] times in the period; NULL = no repeat count. */
    @ColumnInfo(name = "repeat_unit") val repeatUnit: String? = null,
    @ColumnInfo(name = "repeat_count") val repeatCount: Int? = null,
    /** Schema v11 (GOAL-10): when the goal was made; NULL for goals made before v11. */
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long? = null,
)
