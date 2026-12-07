package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** Schema v12 (ACH-07): a goal group the user named ("Morning routine"); goals of any area can be in several. */
@Entity(tableName = "goal_groups")
data class GoalGroupEntity(
    @PrimaryKey val uid: String,
    val name: String,
    val icon: String?,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
)
