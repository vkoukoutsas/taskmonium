package com.vkoukoutsas.taskmonium.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.dao.PrivacyDao
import com.vkoukoutsas.taskmonium.core.database.entity.AchievementEntity
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RetainedDailyTotalEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RuleResultEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** DNT-01 / DNT-04 / DNT-07 on the JVM: converting an app keeps only what its policy allows. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class PrivacyDaoJvmTest {
    private lateinit var db: TaskmoniumDatabase
    private val dao get() = db.privacyDao()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, TaskmoniumDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    private suspend fun populate() {
        val category = db.categoryDao().insert(CategoryEntity(name = "Social", colorArgb = 0))
        db.appDao().upsertMetadata(listOf(app("insta"), app("docs")))
        db.appDao().setCategory("insta", category)
        db.usageSessionDao().insertAll(
            listOf(
                session("insta", 0, 60_000, day = 1),
                session("insta", 100_000, 130_000, day = 1),
                session("insta", 200_000, 210_000, day = 2),
                session("insta", 300_000, 400_000, day = 2, device = "tablet"),
                session("docs", 0, 50_000, day = 1),
            ),
        )
        db.usageRuleDao().upsert(rule("insta-limit", "APP", "insta"))
        db.usageRuleDao().upsert(rule("total", "TOTAL", null))
        db.ruleResultDao().insertNew(listOf(result("insta-limit"), result("total")))
    }

    @Test
    fun `keep daily totals sums this phone's days and removes detail, metadata and the app's goals`() = runTest {
        populate()

        dao.keepDailyTotals("insta", now = 1_000_000)

        assertThat(dao.allTotals()).containsExactly(
            RetainedDailyTotalEntity("insta", 1, 90_000),
            RetainedDailyTotalEntity("insta", 2, 10_000),
        )
        assertThat(db.usageSessionDao().sessionsOfDays(0, 10).map { it.packageName }.toSet()).containsExactly("docs")
        assertThat(db.appDao().all().map { it.packageName }).containsExactly("docs")
        assertThat(db.usageRuleDao().all().map { it.uid }).containsExactly("total")
        assertThat(db.ruleResultDao().all().map { it.ruleUid }).containsExactly("total")
        val policy = dao.policyOf("insta")!!
        assertThat(policy.mode).isEqualTo(PrivacyDao.DAILY_TOTALS)
        assertThat(policy.countedUntilMs).isEqualTo(1_000_000)
    }

    @Test
    fun `erase and exclude removes the totals too, track again keeps earlier totals`() = runTest {
        populate()
        dao.keepDailyTotals("insta", now = 1_000)
        dao.addCounted(listOf(RetainedDailyTotalEntity("insta", 2, 5_000)), mapOf("insta" to 2_000L))
        assertThat(dao.allTotals().single { it.dayEpoch == 2L }.foregroundMs).isEqualTo(15_000)
        assertThat(dao.policyOf("insta")!!.countedUntilMs).isEqualTo(2_000)

        dao.trackAgain("insta", now = 3_000)
        assertThat(dao.policyOf("insta")!!.mode).isEqualTo(PrivacyDao.TRACKED)
        assertThat(dao.policyOf("insta")!!.effectiveMs).isEqualTo(3_000)
        assertThat(dao.allTotals()).hasSize(2)

        dao.eraseAndExclude("insta", now = 4_000)
        assertThat(dao.allTotals()).isEmpty()
        assertThat(dao.policyOf("insta")!!.mode).isEqualTo(PrivacyDao.EXCLUDE)
        assertThat(dao.checkpointLog()).isAtLeast(0)

        dao.trackAgain("unknown", now = 5_000) // no policy: nothing to do
        assertThat(dao.policyOf("unknown")).isNull()
    }

    @Test
    fun `REV-15 eraseAndExclude and keepDailyTotals remove achievements for the app's rules`() = runTest {
        populate()
        db.usageRuleDao().upsert(rule("docs-limit", "APP", "docs"))
        db.achievementDao().insertNew(
            listOf(
                achievement("a-insta", ruleUid = "insta-limit", ruleName = "Instagram"),
                achievement("a-docs", ruleUid = "docs-limit", ruleName = "Docs"),
                achievement("a-total", ruleUid = "total", ruleName = "All screen time"),
                achievement("a-cat", scope = "CATEGORY", scopeRef = "1"),
            ),
        )

        dao.eraseAndExclude("insta", now = 4_000)
        assertThat(db.achievementDao().all().map { it.uid })
            .containsExactly("a-docs", "a-total", "a-cat")

        dao.keepDailyTotals("docs", now = 5_000)
        assertThat(db.achievementDao().all().map { it.uid })
            .containsExactly("a-total", "a-cat")
    }

    private fun session(pkg: String, start: Long, end: Long, day: Long, device: String? = null) =
        UsageSessionEntity(packageName = pkg, startMillis = start, endMillis = end, dayEpoch = day, deviceId = device)

    private fun app(pkg: String) = AppEntity(
        packageName = pkg,
        label = pkg,
        systemCategory = "UNDEFINED",
        isInstalled = true,
        excludedByDefault = false,
        firstSeenMillis = 0,
    )

    private fun rule(uid: String, targetType: String, pkg: String?) =
        UsageRuleEntity(uid = uid, targetType = targetType, targetPackage = pkg, type = "LIMIT", minutesPerDay = 60)

    private fun result(uid: String) = RuleResultEntity(uid, "PERIOD", 1, 1, "OVER", 1, 1, null, "{}", "FINAL", 0)

    private fun achievement(
        uid: String,
        ruleUid: String = "",
        ruleName: String? = null,
        scope: String = "RULE",
        scopeRef: String = "",
    ) = AchievementEntity(
        uid = uid,
        kind = "STREAK",
        ruleUid = ruleUid,
        ruleName = ruleName,
        scope = scope,
        scopeRef = scopeRef,
        scopeName = null,
        threshold = 3,
        earnedDay = 1L,
        earnedAtMs = 1_000L,
        source = "FINAL",
        celebrated = true,
    )
}
