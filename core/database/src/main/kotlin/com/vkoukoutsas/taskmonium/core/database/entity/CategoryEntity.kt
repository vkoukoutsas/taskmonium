package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/** User-defined app category (CAT epic). */
@Entity(tableName = "categories", indices = [Index(value = ["uid"], unique = true)])
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "color_argb") val colorArgb: Long,
    @ColumnInfo(name = "icon_key") val iconKey: String? = null,
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
    /** Schema v8 (DATA-06): stable identity across edits, export and import; never changes once set. */
    @ColumnInfo(defaultValue = "") val uid: String = UUID.randomUUID().toString(),
)
