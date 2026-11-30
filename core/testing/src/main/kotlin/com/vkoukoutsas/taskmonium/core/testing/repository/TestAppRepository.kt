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

    override suspend fun setExcluded(packageName: String, excluded: Boolean?) = apps.update { map ->
        map[packageName]?.let { map + (packageName to it.copy(isExcluded = excluded ?: false)) } ?: map
    }

    override suspend fun setCategory(packageName: String, categoryId: Long?) = apps.update { map ->
        map[packageName]?.let { map + (packageName to it.copy(categoryId = categoryId)) } ?: map
    }
}
