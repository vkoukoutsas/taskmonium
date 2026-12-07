package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import com.vkoukoutsas.taskmonium.core.database.entity.DeviceEntity

/** DATA-08 / DATA-09a: phones whose exports were imported. Written only by [ImportDao.apply]. */
@Dao
interface DeviceDao {
    @Query("SELECT * FROM devices ORDER BY id")
    suspend fun all(): List<DeviceEntity>
}
