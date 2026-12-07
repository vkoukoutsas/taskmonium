package com.vkoukoutsas.taskmonium.core.testing.repository

import com.vkoukoutsas.taskmonium.core.data.repository.GoalGroupRepository
import com.vkoukoutsas.taskmonium.core.model.GoalGroup
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** In-memory [GoalGroupRepository]. */
class TestGoalGroupRepository : GoalGroupRepository {
    private val groups = MutableStateFlow<List<GoalGroup>>(emptyList())
    private var nextId = 1

    override fun observeGroups(): Flow<List<GoalGroup>> = groups.map { all -> all.sortedBy { it.createdAtMs } }

    override suspend fun save(group: GoalGroup, nowMillis: Long): String {
        require(group.name.isNotBlank()) { "A group needs a name" }
        val uid = group.uid.ifBlank { "group-${nextId++}" }
        val created = if (group.uid.isBlank()) nowMillis else group.createdAtMs
        val saved = group.copy(uid = uid, name = group.name.trim(), createdAtMs = created)
        groups.value = groups.value.filterNot { it.uid == uid } + saved
        return uid
    }

    override suspend fun delete(uid: String) {
        groups.value = groups.value.filterNot { it.uid == uid }
    }
}
