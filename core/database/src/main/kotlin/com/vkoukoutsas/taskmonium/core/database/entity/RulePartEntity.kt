package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * Schema v10 (CMB-01): one part of a combined goal (`usage_rules.target_type = 'COMBINED'`): the part's rule uid and
 * its [position] (0 = first). Both ends cascade: deleting the combined goal removes its parts' links, and deleting a
 * part's goal removes that link (the repository then pauses the combined goal as a draft, CMB-03).
 */
@Entity(
    tableName = "rule_parts",
    primaryKeys = ["combined_uid", "part_uid"],
    foreignKeys = [
        ForeignKey(
            entity = UsageRuleEntity::class,
            parentColumns = ["uid"],
            childColumns = ["combined_uid"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = UsageRuleEntity::class,
            parentColumns = ["uid"],
            childColumns = ["part_uid"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["part_uid"], name = "index_rule_parts_part")],
)
data class RulePartEntity(
    @ColumnInfo(name = "combined_uid") val combinedUid: String,
    @ColumnInfo(name = "part_uid") val partUid: String,
    val position: Int,
)
