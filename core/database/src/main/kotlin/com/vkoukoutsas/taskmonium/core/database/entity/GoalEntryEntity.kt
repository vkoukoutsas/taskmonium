package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Schema v5 (CUS-02): one thing logged by hand for a custom goal. It counts for the local [day] (epoch day), which
 * the user may backdate; [loggedAtMs] is when it was recorded. Tied to the rule by its stable uid (no foreign key:
 * deleting a goal deletes its entries in the same transaction, archiving keeps them).
 */
@Entity(
    tableName = "goal_entries",
    indices = [Index(value = ["rule_uid", "day"]), Index(value = ["uid"], unique = true)],
)
data class GoalEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    @ColumnInfo(name = "rule_uid") val ruleUid: String,
    val day: Long,
    @ColumnInfo(name = "logged_at") val loggedAtMs: Long,
    val amount: Int,
    val note: String? = null,
)
