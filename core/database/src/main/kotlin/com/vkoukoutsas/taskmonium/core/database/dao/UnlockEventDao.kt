package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.vkoukoutsas.taskmonium.core.database.entity.UnlockEventEntity
import kotlinx.coroutines.flow.Flow

/** TRK-06: unlocks counted by instant, so any range in any zone is exact. */
@Dao
interface UnlockEventDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(events: List<UnlockEventEntity>)

    @Query("SELECT COUNT(*) FROM unlock_events WHERE at_ms >= :fromMs AND at_ms < :toMs")
    fun observeCount(fromMs: Long, toMs: Long): Flow<Int>
}
