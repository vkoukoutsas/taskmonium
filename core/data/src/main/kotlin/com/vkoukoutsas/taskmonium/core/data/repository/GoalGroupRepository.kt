package com.vkoukoutsas.taskmonium.core.data.repository

import com.vkoukoutsas.taskmonium.core.database.dao.GoalGroupDao
import com.vkoukoutsas.taskmonium.core.database.entity.GoalGroupEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalGroupMemberEntity
import com.vkoukoutsas.taskmonium.core.model.GoalGroup
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.UUID
import javax.inject.Inject

/** ACH-07: goal groups. A deleted goal leaves its groups by itself (the table cascades). */
interface GoalGroupRepository {
    fun observeGroups(): Flow<List<GoalGroup>>

    /** Creates ([GoalGroup.uid] blank) or replaces a group with exactly its goals; returns its uid. */
    suspend fun save(group: GoalGroup, nowMillis: Long): String

    suspend fun delete(uid: String)
}

internal class DefaultGoalGroupRepository @Inject constructor(private val dao: GoalGroupDao) : GoalGroupRepository {
    override fun observeGroups(): Flow<List<GoalGroup>> =
        combine(dao.observeGroups(), dao.observeMembers()) { groups, members ->
            val byGroup = members.groupBy({ it.groupUid }, { it.ruleUid })
            groups.map { GoalGroup(it.uid, it.name, it.icon, byGroup[it.uid].orEmpty().toSet(), it.createdAtMs) }
        }

    override suspend fun save(group: GoalGroup, nowMillis: Long): String {
        val name = group.name.trim().take(GoalGroup.MAX_NAME_LENGTH)
        require(name.isNotEmpty()) { "A group needs a name" }
        val uid = group.uid.ifBlank { UUID.randomUUID().toString() }
        val createdAt = if (group.uid.isBlank()) nowMillis else group.createdAtMs
        dao.saveGroup(
            GoalGroupEntity(uid, name, group.icon?.takeIf { it.isNotBlank() }, createdAt),
            group.ruleUids.map { GoalGroupMemberEntity(uid, it) },
        )
        return uid
    }

    override suspend fun delete(uid: String) = dao.deleteGroup(uid)
}
