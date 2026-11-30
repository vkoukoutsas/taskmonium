package com.vkoukoutsas.taskmonium.core.data.repository

import com.vkoukoutsas.taskmonium.core.data.mapping.toTrackedApp
import com.vkoukoutsas.taskmonium.core.database.dao.AppDao
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** Apps seen in usage data and the user's choices about them (hide, category). */
interface AppRepository {
    fun observeApp(packageName: String): Flow<TrackedApp?>
    fun observeApps(): Flow<List<TrackedApp>>

    /** null = back to the default (launchers/System UI hidden, everything else shown). */
    suspend fun setExcluded(packageName: String, excluded: Boolean?)

    /** CAT-03 / DET-03; null = Uncategorized. */
    suspend fun setCategory(packageName: String, categoryId: Long?)

    /** CAT-03 bulk assignment; null = Uncategorized. */
    suspend fun setCategory(packageNames: Collection<String>, categoryId: Long?)
}

internal class DefaultAppRepository @Inject constructor(private val appDao: AppDao) : AppRepository {
    override fun observeApp(packageName: String): Flow<TrackedApp?> =
        appDao.observeApp(packageName).map { it?.toTrackedApp() }

    override fun observeApps(): Flow<List<TrackedApp>> = appDao.observeAll().map { list ->
        list.map { it.toTrackedApp() }
    }

    override suspend fun setExcluded(packageName: String, excluded: Boolean?) =
        appDao.setUserExcluded(packageName, excluded)

    override suspend fun setCategory(packageName: String, categoryId: Long?) =
        appDao.setCategory(packageName, categoryId)

    override suspend fun setCategory(packageNames: Collection<String>, categoryId: Long?) {
        if (packageNames.isNotEmpty()) appDao.setCategory(packageNames.toList(), categoryId)
    }
}
