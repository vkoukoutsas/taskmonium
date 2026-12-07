package com.vkoukoutsas.taskmonium.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** REV-18: [AppDao.setCategory] chunks bulk updates past SQLite's bind-parameter limit. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class AppDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        TaskmoniumDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val appDao = db.appDao()
    private val categoryDao = db.categoryDao()

    @After
    fun tearDown() = db.close()

    @Test
    fun `setCategory chunks updates past 1000 package names`() = runTest {
        val count = 1_205
        val packages = (0 until count).map { "com.example.app$it" }
        val untouched = "com.example.untouched"
        appDao.upsertMetadata((packages + untouched).map(::app))
        val categoryId = categoryDao.insert(CategoryEntity(name = "Work", colorArgb = 1))

        appDao.setCategory(packages, categoryId)

        val stored = appDao.all().associateBy { it.packageName }
        assertThat(packages.all { stored.getValue(it).categoryId == categoryId }).isTrue()
        assertThat(stored.getValue(untouched).categoryId).isNull()

        appDao.setCategory(packages, null)
        assertThat(appDao.observeAll().first().all { it.categoryId == null }).isTrue()
    }

    private fun app(pkg: String) = AppEntity(
        packageName = pkg,
        label = pkg,
        systemCategory = "UNDEFINED",
        isInstalled = true,
        excludedByDefault = false,
        firstSeenMillis = 0,
    )
}
