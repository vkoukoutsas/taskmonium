package com.vkoukoutsas.taskmonium.core.testing.repository

import com.vkoukoutsas.taskmonium.core.data.repository.AchievementRepository
import com.vkoukoutsas.taskmonium.core.model.Achievement
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** In-memory [AchievementRepository]: unique per [Achievement.key], like the table. */
class TestAchievementRepository : AchievementRepository {
    private val rows = MutableStateFlow<Map<String, Achievement>>(emptyMap())
    private var nextId = 1

    override fun observeAll(): Flow<List<Achievement>> = rows.map { all ->
        all.values.sortedWith(compareByDescending<Achievement> { it.earnedDay }.thenByDescending { it.threshold })
    }

    override suspend fun addNew(achievements: List<Achievement>, earnedAtMs: Long): List<Achievement> {
        val next = rows.value.toMutableMap()
        val added = achievements.filter { it.key !in next }.distinctBy { it.key }.map {
            it.copy(uid = it.uid.ifBlank { "ach-${nextId++}" }, earnedAtMs = earnedAtMs)
        }
        added.forEach { next[it.key] = it }
        rows.value = next
        return added
    }

    override suspend fun uncelebrated(): List<Achievement> =
        rows.value.values.filterNot { it.celebrated }.sortedWith(compareBy({ it.earnedDay }, { it.threshold }))

    override suspend fun markCelebrated(uids: List<String>) {
        rows.value = rows.value.mapValues { (_, it) -> if (it.uid in uids) it.copy(celebrated = true) else it }
    }

    fun all(): List<Achievement> = rows.value.values.toList()
}
