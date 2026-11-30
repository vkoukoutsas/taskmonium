package com.vkoukoutsas.taskmonium.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.vkoukoutsas.taskmonium.core.database.dao.AppDao
import com.vkoukoutsas.taskmonium.core.database.dao.CategoryDao
import com.vkoukoutsas.taskmonium.core.database.dao.UsageRuleDao
import com.vkoukoutsas.taskmonium.core.database.dao.UsageSessionDao
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity

/**
 * Schema version history:
 *   1 - usage_sessions, apps, categories, usage_rules (categories/rules tables used from M2/M3)
 * Next changes -> bump version + AutoMigration + MigrationTest (INFRA-14).
 */
@Database(
    entities = [
        UsageSessionEntity::class,
        AppEntity::class,
        CategoryEntity::class,
        UsageRuleEntity::class,
    ],
    version = 1,
    exportSchema = true,
    autoMigrations = [],
)
abstract class TaskmoniumDatabase : RoomDatabase() {
    abstract fun usageSessionDao(): UsageSessionDao
    abstract fun appDao(): AppDao
    abstract fun categoryDao(): CategoryDao
    abstract fun usageRuleDao(): UsageRuleDao
}
