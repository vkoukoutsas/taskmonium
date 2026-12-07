package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.vkoukoutsas.taskmonium.core.database.entity.AchievementEntity
import kotlinx.coroutines.flow.Flow

/** ACH-01: achievements are only ever added; a second earn of the same one is ignored (A1). */
@Dao
interface AchievementDao {
    /** Row ids, -1 for ones already earned. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNew(achievements: List<AchievementEntity>): List<Long>

    @Query("SELECT * FROM achievements ORDER BY earned_day DESC, earned_at_ms DESC, threshold DESC")
    fun observeAll(): Flow<List<AchievementEntity>>

    @Query("SELECT * FROM achievements")
    suspend fun all(): List<AchievementEntity>

    @Query("SELECT * FROM achievements WHERE celebrated = 0 ORDER BY earned_day, threshold")
    suspend fun uncelebrated(): List<AchievementEntity>

    @Query("UPDATE achievements SET celebrated = 1 WHERE uid IN (:uids)")
    suspend fun markCelebrated(uids: List<String>)
}
