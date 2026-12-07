package com.vkoukoutsas.taskmonium.core.data.repository

import com.vkoukoutsas.taskmonium.core.database.dao.AchievementDao
import com.vkoukoutsas.taskmonium.core.database.entity.AchievementEntity
import com.vkoukoutsas.taskmonium.core.model.Achievement
import com.vkoukoutsas.taskmonium.core.model.AchievementKind
import com.vkoukoutsas.taskmonium.core.model.AchievementScope
import com.vkoukoutsas.taskmonium.core.model.ResultSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

/** ACH-01: achievements, only ever added (A1). */
interface AchievementRepository {
    fun observeAll(): Flow<List<Achievement>>

    /** Stores the ones not earned yet and returns them; ones earned before are left as they are. */
    suspend fun addNew(achievements: List<Achievement>, earnedAtMs: Long): List<Achievement>

    /** ACH-04: earned but not celebrated yet, oldest first. */
    suspend fun uncelebrated(): List<Achievement>

    suspend fun markCelebrated(uids: List<String>)
}

internal class DefaultAchievementRepository @Inject constructor(private val dao: AchievementDao) :
    AchievementRepository {
    override fun observeAll(): Flow<List<Achievement>> =
        dao.observeAll().map { rows -> rows.mapNotNull { it.toModel() } }

    override suspend fun addNew(achievements: List<Achievement>, earnedAtMs: Long): List<Achievement> {
        if (achievements.isEmpty()) return emptyList()
        val withIds = achievements.map {
            it.copy(uid = it.uid.ifBlank { UUID.randomUUID().toString() }, earnedAtMs = earnedAtMs)
        }
        val ids = dao.insertNew(withIds.map { it.toEntity() })
        return withIds.filterIndexed { index, _ -> ids[index] != -1L }
    }

    override suspend fun uncelebrated(): List<Achievement> = dao.uncelebrated().mapNotNull { it.toModel() }

    override suspend fun markCelebrated(uids: List<String>) {
        if (uids.isNotEmpty()) dao.markCelebrated(uids)
    }
}

internal fun Achievement.toEntity() = AchievementEntity(
    uid = uid,
    kind = kind.name,
    ruleUid = ruleUid.orEmpty(),
    ruleName = ruleName,
    scope = scope.name,
    scopeRef = scopeRef.orEmpty(),
    scopeName = scopeName,
    threshold = threshold,
    earnedDay = earnedDay.toEpochDay(),
    earnedAtMs = earnedAtMs,
    source = source.name,
    celebrated = celebrated,
)

/** A kind, scope or source this version doesn't know (a newer app's row) is skipped. */
internal fun AchievementEntity.toModel(): Achievement? {
    val kind = AchievementKind.entries.firstOrNull { it.name == kind }
    val scope = AchievementScope.entries.firstOrNull { it.name == scope }
    val source = ResultSource.entries.firstOrNull { it.name == source }
    if (kind == null || scope == null || source == null) return null
    return Achievement(
        kind = kind,
        scope = scope,
        threshold = threshold,
        earnedDay = LocalDate.ofEpochDay(earnedDay),
        source = source,
        ruleUid = ruleUid.ifEmpty { null },
        ruleName = ruleName,
        scopeRef = scopeRef.ifEmpty { null },
        scopeName = scopeName,
        uid = uid,
        earnedAtMs = earnedAtMs,
        celebrated = celebrated,
    )
}
