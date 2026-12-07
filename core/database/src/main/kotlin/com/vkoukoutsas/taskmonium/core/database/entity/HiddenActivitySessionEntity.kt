package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * FIT-19: an imported activity session the user hid (deleted or wrong in Health Connect). A table of its own, so a
 * sync that upserts the session again keeps it hidden; the imported row itself is never deleted.
 */
@Entity(tableName = "hidden_activity_sessions")
data class HiddenActivitySessionEntity(
    @PrimaryKey @ColumnInfo(name = "hc_id") val hcId: String,
    @ColumnInfo(name = "hidden_at_ms") val hiddenAtMs: Long,
)
