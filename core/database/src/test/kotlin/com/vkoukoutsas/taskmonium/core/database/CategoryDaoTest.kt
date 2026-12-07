package com.vkoukoutsas.taskmonium.core.database

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Real Room + SQLite on the JVM (Robolectric): CAT-02 seeding SQL, CAT-03 bulk assignment, CAT-05 delete → SET NULL,
 * CAT-07 delete with rules, GOAL-11 foreign key.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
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
    fun `seed assigns only uncategorized apps by system category, once`() = runTest {
        db.appDao().upsertMetadata(listOf(app("insta", "SOCIAL"), app("yt", "VIDEO"), app("notes", "UNDEFINED")))
        db.categoryDao().insert(CategoryEntity(name = "Mine", colorArgb = 1)).let { mine ->
            db.appDao().setCategory("yt", mine)
            db.categoryDao().delete(mine) // yt is uncategorized again, the table is empty
        }

        val seeded = db.categoryDao().seedIfEmpty(
            listOf(
                CategoryEntity(name = "Social", colorArgb = 1) to listOf("SOCIAL"),
                CategoryEntity(name = "Entertainment", colorArgb = 2) to listOf("VIDEO", "AUDIO"),
            ),
        )
        val categories = db.categoryDao().observeAll().first().associateBy { it.name }
        val apps = db.appDao().observeAll().first().associateBy { it.packageName }
        assertThat(seeded).isTrue()
        assertThat(apps.getValue("insta").categoryId).isEqualTo(categories.getValue("Social").id)
        assertThat(apps.getValue("yt").categoryId).isEqualTo(categories.getValue("Entertainment").id)
        assertThat(apps.getValue("notes").categoryId).isNull()

        assertThat(db.categoryDao().seedIfEmpty(listOf(CategoryEntity(name = "Again", colorArgb = 3) to emptyList())))
            .isFalse()
        assertThat(db.categoryDao().count()).isEqualTo(2)
    }

    @Test
    fun `bulk assignment, then delete leaves the apps uncategorized`() = runTest {
        db.appDao().upsertMetadata(listOf(app("a", "UNDEFINED"), app("b", "UNDEFINED"), app("c", "UNDEFINED")))
        val id = db.categoryDao().insert(CategoryEntity(name = "German learning", colorArgb = 1))
        db.appDao().setCategory(listOf("a", "b"), id)
        assertThat(db.appDao().observeAll().first().sortedBy { it.packageName }.map { it.categoryId })
            .containsExactly(id, id, null).inOrder()

        db.categoryDao().deleteWithRules(id, "German learning", deleteRules = false)
        assertThat(db.appDao().observeAll().first().map { it.categoryId }).containsExactly(null, null, null)
    }

    @Test
    fun `deleting a category disables its rules as drafts, other rules untouched`() = runTest {
        val learning = db.categoryDao().insert(CategoryEntity(name = "German learning", colorArgb = 1))
        val entertainment = db.categoryDao().insert(CategoryEntity(name = "Entertainment", colorArgb = 2))
        db.usageRuleDao().upsert(rule("r1", "CATEGORY", categoryId = learning, type = "MIN_GOAL"))
        db.usageRuleDao().upsert(rule("r2", "CATEGORY", categoryId = entertainment, type = "LIMIT"))
        db.usageRuleDao().upsert(rule("r3", "TOTAL"))

        assertThat(db.usageRuleDao().observeForCategory(learning).first().map { it.uid }).containsExactly("r1")
        db.categoryDao().deleteWithRules(learning, "German learning", deleteRules = false)

        val rules = db.usageRuleDao().observeAll().first().associateBy { it.uid }
        assertThat(rules.getValue("r1").enabled).isFalse()
        assertThat(rules.getValue("r1").targetCategoryId).isNull()
        assertThat(rules.getValue("r1").targetLabel).isEqualTo("German learning")
        assertThat(rules.getValue("r2").enabled).isTrue()
        assertThat(rules.getValue("r2").targetCategoryId).isEqualTo(entertainment)
        assertThat(rules.getValue("r3").enabled).isTrue()
        val orphans = db.usageRuleDao().observeAll().first()
            .filter { it.enabled && it.targetType == "CATEGORY" && it.targetCategoryId == null }
        assertThat(orphans).isEmpty()
    }

    @Test
    fun `deleting a category can delete its rules instead`() = runTest {
        val learning = db.categoryDao().insert(CategoryEntity(name = "German learning", colorArgb = 1))
        db.usageRuleDao().upsert(rule("r1", "CATEGORY", categoryId = learning))
        db.usageRuleDao().upsert(rule("r2", "TOTAL"))
        db.categoryDao().deleteWithRules(learning, "German learning", deleteRules = true)
        assertThat(db.usageRuleDao().observeAll().first().map { it.uid }).containsExactly("r2")
        assertThat(db.categoryDao().count()).isEqualTo(0)
    }

    @Test
    fun `deleting a category with deleteRules pauses referencing combined goals`() = runTest {
        val learning = db.categoryDao().insert(CategoryEntity(name = "German learning", colorArgb = 1))
        val social = db.categoryDao().insert(CategoryEntity(name = "Social", colorArgb = 2))
        db.usageRuleDao().upsert(rule("cat-learn", "CATEGORY", categoryId = learning, type = "MIN_GOAL"))
        db.usageRuleDao().upsert(rule("cat-social", "CATEGORY", categoryId = social, type = "MIN_GOAL"))
        db.usageRuleDao().upsert(rule("total", "TOTAL", type = "MIN_GOAL"))
        db.usageRuleDao().upsertCombined(
            UsageRuleEntity(
                uid = "combo-affected",
                targetType = "COMBINED",
                type = "MIN_GOAL",
                minutesPerDay = 100,
                metric = "COMBINED",
                enabled = true,
            ),
            listOf("cat-learn", "total"),
        )
        db.usageRuleDao().upsertCombined(
            UsageRuleEntity(
                uid = "combo-other",
                targetType = "COMBINED",
                type = "MIN_GOAL",
                minutesPerDay = 100,
                metric = "COMBINED",
                enabled = true,
            ),
            listOf("cat-social", "total"),
        )

        db.categoryDao().deleteWithRules(learning, "German learning", deleteRules = true)

        val rules = db.usageRuleDao().all().associateBy { it.uid }
        assertThat(rules).doesNotContainKey("cat-learn")
        assertThat(rules.getValue("combo-affected").enabled).isFalse()
        assertThat(rules.getValue("combo-other").enabled).isTrue()
        val partsByCombo = db.usageRuleDao().allParts().groupBy { it.combinedUid }
        assertThat(partsByCombo["combo-affected"].orEmpty().map { it.partUid }).containsExactly("total")
        assertThat(partsByCombo["combo-other"].orEmpty().map { it.partUid })
            .containsExactly("cat-social", "total").inOrder()
    }

    @Test
    fun `a rule can't point at a category that doesn't exist`() = runTest {
        assertThrows(SQLiteConstraintException::class.java) {
            kotlinx.coroutines.runBlocking { db.usageRuleDao().upsert(rule("r1", "CATEGORY", categoryId = 42)) }
        }
    }

    private fun app(pkg: String, systemCategory: String) = AppEntity(
        packageName = pkg,
        label = pkg,
        systemCategory = systemCategory,
        isInstalled = true,
        excludedByDefault = false,
        firstSeenMillis = 0,
    )

    private fun rule(uid: String, targetType: String, categoryId: Long? = null, type: String = "LIMIT") =
        UsageRuleEntity(
            uid = uid,
            targetType = targetType,
            targetCategoryId = categoryId,
            type = type,
            minutesPerDay = 60,
        )
}
