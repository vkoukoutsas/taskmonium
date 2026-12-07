package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {

    @Query("SELECT * FROM apps WHERE package_name = :packageName")
    fun observeApp(packageName: String): Flow<AppEntity?>

    @Query("SELECT * FROM apps ORDER BY label COLLATE NOCASE")
    fun observeAll(): Flow<List<AppEntity>>

    @Query("SELECT package_name FROM apps")
    suspend fun knownPackages(): List<String>

    /** DATA-01: every app, for the export. */
    @Query("SELECT * FROM apps ORDER BY package_name")
    suspend fun all(): List<AppEntity>

    /**
     * Inserts unknown apps and refreshes SYSTEM-derived columns of known ones,
     * without touching the user's columns (category_id, user_excluded).
     * ARCH-06: the update matches only rows whose values differ, so an unchanged app fires no invalidation trigger.
     */
    @Transaction
    suspend fun upsertMetadata(apps: List<AppEntity>) {
        insertIgnore(apps)
        apps.forEach {
            updateMetadata(it.packageName, it.label, it.systemCategory, it.isInstalled, it.excludedByDefault)
        }
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(apps: List<AppEntity>)

    @Query(
        """
        UPDATE apps SET label = :label, system_category = :systemCategory, is_installed = :isInstalled,
                        excluded_by_default = :excludedByDefault
        WHERE package_name = :packageName
          AND (label IS NOT :label OR system_category IS NOT :systemCategory OR is_installed IS NOT :isInstalled
               OR excluded_by_default IS NOT :excludedByDefault)
        """,
    )
    suspend fun updateMetadata(
        packageName: String,
        label: String,
        systemCategory: String,
        isInstalled: Boolean,
        excludedByDefault: Boolean,
    )

    @Query("UPDATE apps SET is_installed = 0 WHERE package_name = :packageName")
    suspend fun markUninstalled(packageName: String)

    @Query("UPDATE apps SET user_excluded = :excluded WHERE package_name = :packageName")
    suspend fun setUserExcluded(packageName: String, excluded: Boolean?)

    @Query("UPDATE apps SET category_id = :categoryId WHERE package_name = :packageName")
    suspend fun setCategory(packageName: String, categoryId: Long?)

    /** CAT-03 bulk assignment: one statement, so all apps move together. */
    @Query("UPDATE apps SET category_id = :categoryId WHERE package_name IN (:packageNames)")
    suspend fun setCategory(packageNames: List<String>, categoryId: Long?)
}
