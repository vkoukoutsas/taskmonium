package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Schema v9 (DATA-08 / DATA-09a): a phone whose export was imported, by its export device id.
 *
 * [thisPhone] marks an earlier installation of this same phone (after a reinstall the export id changes): its sessions
 * are stored as this phone's (`usage_sessions.device_id` NULL). Other phones keep their id on every session.
 * [lastExportMs] is the `exportedAt` of the newest export imported for it, so an older file never replaces newer rows.
 */
@Entity(tableName = "devices")
data class DeviceEntity(
    @PrimaryKey val id: String,
    val label: String,
    @ColumnInfo(name = "this_phone", defaultValue = "0") val thisPhone: Boolean = false,
    @ColumnInfo(name = "last_export_ms") val lastExportMs: Long? = null,
    @ColumnInfo(name = "imported_at_ms") val importedAtMs: Long? = null,
)
