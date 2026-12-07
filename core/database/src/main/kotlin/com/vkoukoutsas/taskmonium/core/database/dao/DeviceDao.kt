package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import com.vkoukoutsas.taskmonium.core.database.entity.DeviceEntity
import kotlinx.coroutines.flow.Flow

/** DATA-08 / DATA-09a: phones whose exports were imported. Written only by [ImportDao.apply]. */
@Dao
interface DeviceDao {
    @Query("SELECT * FROM devices ORDER BY id")
    suspend fun all(): List<DeviceEntity>

    /** DATA-10: imported phones other than this one, by label. */
    @Query("SELECT * FROM devices WHERE this_phone = 0 ORDER BY label, id")
    fun observeOtherPhones(): Flow<List<DeviceEntity>>
}
