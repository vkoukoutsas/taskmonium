package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** TRK-06: one unlock (the OS's KEYGUARD_HIDDEN) at an instant; re-reading the same log stores nothing new. */
@Entity(tableName = "unlock_events")
data class UnlockEventEntity(@PrimaryKey @ColumnInfo(name = "at_ms") val atMs: Long)
