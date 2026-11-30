package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Metadata cache for every package seen in usage data, plus the user's choices about it.
 * System-derived columns (label, system_category, excluded_by_default, is_installed) are refreshed on ingestion;
 * user columns (category_id, user_excluded) are never touched by ingestion.
 */
@Entity(
    tableName = "apps",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.SET_NULL, // deleting a category makes its apps "Uncategorized"
        ),
    ],
    indices = [Index("category_id")],
)
data class AppEntity(
    @PrimaryKey @ColumnInfo(name = "package_name") val packageName: String,
    val label: String,
    /** SystemAppCategory name. */
    @ColumnInfo(name = "system_category") val systemCategory: String,
    @ColumnInfo(name = "is_installed") val isInstalled: Boolean,
    /** Launchers / System UI. */
    @ColumnInfo(name = "excluded_by_default") val excludedByDefault: Boolean,
    /** null = follow the default; true/false = user override. */
    @ColumnInfo(name = "user_excluded") val userExcluded: Boolean? = null,
    @ColumnInfo(name = "category_id") val categoryId: Long? = null,
    @ColumnInfo(name = "first_seen_ms") val firstSeenMillis: Long,
)
