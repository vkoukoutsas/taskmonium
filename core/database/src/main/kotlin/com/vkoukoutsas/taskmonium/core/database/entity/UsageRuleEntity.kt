package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A daily goal or limit (GOAL epic).
 * target_type: APP | CATEGORY | TOTAL; target_value: package name, category id, or null for TOTAL.
 * active_days_mask: bit 0 = Monday ... bit 6 = Sunday (java.time.DayOfWeek.ordinal).
 */
@Entity(tableName = "usage_rules")
data class UsageRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "target_type") val targetType: String,
    @ColumnInfo(name = "target_value") val targetValue: String?,
    /** RuleType name: LIMIT | MAX_GOAL | MIN_GOAL. */
    val type: String,
    @ColumnInfo(name = "minutes_per_day") val minutesPerDay: Int,
    @ColumnInfo(name = "active_days_mask") val activeDaysMask: Int = 0b1111111,
    val enabled: Boolean = true,
)
