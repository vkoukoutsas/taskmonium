package com.vkoukoutsas.taskmonium.core.testing.repository

import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

class TestAppRepository : AppRepository {
    private val apps = MutableStateFlow<Map<String, TrackedApp>>(emptyMap())

    fun setApps(list: List<TrackedApp>) {
        apps.value = list.associateBy { it.packageName }
    }

    override fun observeApp(packageName: String): Flow<TrackedApp?> = apps.map { it[packageName] }
    override fun observeApps(): Flow<List<TrackedApp>> = apps.map { it.values.sortedBy(TrackedApp::label) }

    /** Same rule as the real mapping: a user choice wins, null falls back to [TrackedApp.isExcludedByDefault]. */
    override suspend fun setExcluded(packageName: String, excluded: Boolean?) = apps.update { map ->
        map[packageName]?.let { app ->
            val updated = app.copy(isExcluded = excluded ?: app.isExcludedByDefault, hasUserChoice = excluded != null)
            map + (packageName to updated)
        } ?: map
    }

    override suspend fun setCategory(packageName: String, categoryId: Long?) =
        setCategory(listOf(packageName), categoryId)

    override suspend fun setCategory(packageNames: Collection<String>, categoryId: Long?) = apps.update { map ->
        map.mapValues { (pkg, app) -> if (pkg in packageNames) app.copy(categoryId = categoryId) else app }
    }

    /** Like the FK's ON DELETE SET NULL. */
    fun clearCategory(categoryId: Long) = apps.update { map ->
        map.mapValues { (_, app) -> if (app.categoryId == categoryId) app.copy(categoryId = null) else app }
    }
}
