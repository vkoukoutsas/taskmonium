package com.vkoukoutsas.taskmonium.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * Schema v12 (ACH-07): a goal in a group. Both ends cascade: deleting the group removes its members, deleting a goal
 * takes it out of its groups.
 */
@Entity(
    tableName = "goal_group_members",
    primaryKeys = ["group_uid", "rule_uid"],
    foreignKeys = [
        ForeignKey(
            entity = GoalGroupEntity::class,
            parentColumns = ["uid"],
            childColumns = ["group_uid"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = UsageRuleEntity::class,
            parentColumns = ["uid"],
            childColumns = ["rule_uid"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["rule_uid"], name = "index_goal_group_members_rule")],
)
data class GoalGroupMemberEntity(
    @ColumnInfo(name = "group_uid") val groupUid: String,
    @ColumnInfo(name = "rule_uid") val ruleUid: String,
)
