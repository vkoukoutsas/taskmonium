package com.vkoukoutsas.taskmonium.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** CAT-02 seeding SQL, CAT-03 bulk assignment, CAT-05 delete → SET NULL. */
@RunWith(AndroidJUnit4::class)
class CategoryDaoTest {
    private lateinit var db: TaskmoniumDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, TaskmoniumDatabase::class.java).build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun seedAssignsOnlyUncategorizedAppsBySystemCategoryAndRunsOnce() = runTest {
        db.appDao().upsertMetadata(listOf(app("insta", "SOCIAL"), app("yt", "VIDEO"), app("notes", "UNDEFINED")))
        db.categoryDao().insert(CategoryEntity(name = "Mine", colorArgb = 1)).let { mine ->
            db.appDao().setCategory("yt", mine)
            db.categoryDao().delete(mine) // yt is uncategorized again, table empty
        }

        val seeded = db.categoryDao().seedIfEmpty(
            listOf(
                CategoryEntity(name = "Social", colorArgb = 1) to listOf("SOCIAL"),
                CategoryEntity(name = "Entertainment", colorArgb = 2) to listOf("VIDEO", "AUDIO"),
            ),
        )
        val categories = db.categoryDao().observeAll().first().associateBy { it.name }
        val apps = db.appDao().observeAll().first().associateBy { it.packageName }
        assertEquals(true, seeded)
        assertEquals(categories.getValue("Social").id, apps.getValue("insta").categoryId)
        assertEquals(categories.getValue("Entertainment").id, apps.getValue("yt").categoryId)
        assertNull(apps.getValue("notes").categoryId)

        assertFalse(db.categoryDao().seedIfEmpty(listOf(CategoryEntity(name = "Again", colorArgb = 3) to emptyList())))
        assertEquals(2, db.categoryDao().count())
    }

    @Test
    fun bulkAssignmentAndDeleteLeavesAppsUncategorized() = runTest {
        db.appDao().upsertMetadata(listOf(app("a", "UNDEFINED"), app("b", "UNDEFINED"), app("c", "UNDEFINED")))
        val id = db.categoryDao().insert(CategoryEntity(name = "German learning", colorArgb = 1))
        db.appDao().setCategory(listOf("a", "b"), id)
        assertEquals(
            listOf(id, id, null),
            db.appDao().observeAll().first().sortedBy { it.packageName }.map { it.categoryId },
        )

        db.categoryDao().delete(id)
        assertEquals(listOf(null, null, null), db.appDao().observeAll().first().map { it.categoryId })
    }

    private fun app(pkg: String, systemCategory: String) = AppEntity(
        packageName = pkg,
        label = pkg,
        systemCategory = systemCategory,
        isInstalled = true,
        excludedByDefault = false,
        firstSeenMillis = 0,
    )
}
