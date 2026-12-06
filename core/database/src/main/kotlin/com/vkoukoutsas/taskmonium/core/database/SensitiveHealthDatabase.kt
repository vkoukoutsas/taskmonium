package com.vkoukoutsas.taskmonium.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.vkoukoutsas.taskmonium.core.database.dao.SensitiveRecordDao
import com.vkoukoutsas.taskmonium.core.database.entity.SensitiveRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SensitiveRecordValueEntity

/**
 * HCD-09 (H4): cycle tracking and sexual activity, in their own file [NAME] so Android backup and device transfer can
 * leave it out (`backup_rules.xml`, `data_extraction_rules.xml`). Nothing in it leaves the phone.
 *
 * Schema version history:
 *   1 - sensitive_records + sensitive_record_values.
 * Next changes -> bump [VERSION] + a migration + a migration test. Never a destructive migration.
 */
@Database(
    entities = [SensitiveRecordEntity::class, SensitiveRecordValueEntity::class],
    version = SensitiveHealthDatabase.VERSION,
    exportSchema = true,
)
abstract class SensitiveHealthDatabase : RoomDatabase() {
    abstract fun sensitiveRecordDao(): SensitiveRecordDao

    companion object {
        const val NAME = "health_sensitive.db"
        const val VERSION = 1
    }
}
