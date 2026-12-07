package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.vkoukoutsas.taskmonium.core.database.entity.GoalGroupEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalGroupMemberEntity
import kotlinx.coroutines.flow.Flow

/** ACH-07: goal groups and their members. */
@Dao
interface GoalGroupDao {
    @Query("SELECT * FROM goal_groups ORDER BY created_at_ms, name")
    fun observeGroups(): Flow<List<GoalGroupEntity>>

    @Query("SELECT * FROM goal_group_members")
    fun observeMembers(): Flow<List<GoalGroupMemberEntity>>

    @Query("SELECT * FROM goal_groups")
    suspend fun allGroups(): List<GoalGroupEntity>

    @Query("SELECT * FROM goal_group_members")
    suspend fun allMembers(): List<GoalGroupMemberEntity>

    @Upsert
    suspend fun upsertGroup(group: GoalGroupEntity)

    @Query("DELETE FROM goal_groups WHERE uid = :uid")
    suspend fun deleteGroup(uid: String)

    @Query("DELETE FROM goal_group_members WHERE group_uid = :groupUid")
    suspend fun clearMembers(groupUid: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMembers(members: List<GoalGroupMemberEntity>)

    /** A group with exactly [members] (goals that no longer exist are left out by the caller). */
    @Transaction
    suspend fun saveGroup(group: GoalGroupEntity, members: List<GoalGroupMemberEntity>) {
        upsertGroup(group)
        clearMembers(group.uid)
        insertMembers(members)
    }
}
