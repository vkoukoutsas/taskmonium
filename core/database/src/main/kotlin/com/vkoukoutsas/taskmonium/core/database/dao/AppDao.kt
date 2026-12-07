package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import kotlinx.coroutines.flow.Flow

private const val APP_ID_CHUNK = 500

@Suppress("TooManyFunctions") // app metadata, exclusions and chunked bulk category assignment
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
     * REV-01: an entry with `isInstalled = false` carries fallback values (package name as label, UNDEFINED, hidden),
     * which are used only for a never-seen package. A known app is just marked uninstalled; its cached label,
     * category and exclusion are kept, so its history keeps its name and stays in totals.
     * ARCH-06: the updates match only rows whose values differ, so an unchanged app fires no invalidation trigger.
     */
    @Transaction
    suspend fun upsertMetadata(apps: List<AppEntity>) {
        insertIgnore(apps)
        apps.forEach {
            if (it.isInstalled) {
                updateMetadata(it.packageName, it.label, it.systemCategory, it.isInstalled, it.excludedByDefault)
            } else {
                markUninstalled(it.packageName)
            }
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

    /** Only the install flag changes; label, category and exclusion stay as cached (REV-01). */
    @Query("UPDATE apps SET is_installed = 0 WHERE package_name = :packageName AND is_installed != 0")
    suspend fun markUninstalled(packageName: String)

    @Query("UPDATE apps SET user_excluded = :excluded WHERE package_name = :packageName")
    suspend fun setUserExcluded(packageName: String, excluded: Boolean?)

    @Query("UPDATE apps SET category_id = :categoryId WHERE package_name = :packageName")
    suspend fun setCategory(packageName: String, categoryId: Long?)

    @Query("UPDATE apps SET category_id = :categoryId WHERE package_name IN (:packageNames)")
    suspend fun setCategoryChunk(packageNames: List<String>, categoryId: Long?)

    /** CAT-03 bulk assignment: updates all apps in one transaction, chunked for SQLite's bind limit. */
    @Transaction
    suspend fun setCategory(packageNames: List<String>, categoryId: Long?) {
        packageNames.distinct().chunked(APP_ID_CHUNK).forEach { setCategoryChunk(it, categoryId) }
    }
}
