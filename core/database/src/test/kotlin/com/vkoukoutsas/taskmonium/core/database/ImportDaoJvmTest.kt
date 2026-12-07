package com.vkoukoutsas.taskmonium.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.entity.AchievementEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.DeviceEntity
import com.vkoukoutsas.taskmonium.core.database.entity.FitnessHourEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalEntryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalGroupEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalGroupMemberEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HiddenActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RetainedDailyTotalEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RulePartEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RuleResultEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepSessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepStageEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.database.model.ImportBatch
import com.vkoukoutsas.taskmonium.core.database.model.ImportedAchievement
import com.vkoukoutsas.taskmonium.core.database.model.ImportedApp
import com.vkoukoutsas.taskmonium.core.database.model.ImportedGroup
import com.vkoukoutsas.taskmonium.core.database.model.ImportedRule
import com.vkoukoutsas.taskmonium.core.database.model.SessionWindow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** DATA-08 / DATA-16 on the JVM: the import transaction and what schema 9 keeps apart per phone. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class ImportDaoJvmTest {
    private lateinit var db: TaskmoniumDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, TaskmoniumDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `FIT-16 fitness rows are added once, this phone's rows stay, orphan values are skipped`() = runTest {
        val fitness = db.fitnessDao()
        fun session(id: String, title: String) = ActivitySessionEntity(
            hcId = id,
            startMs = 0,
            endMs = 1_000,
            zoneOffsetSeconds = null,
            hcType = 79,
            activity = "walking",
            title = title,
            sourcePackage = "fit",
            recordingMethod = null,
            activeMs = 1_000,
            lastModifiedMs = 0,
            syncedAtMs = 0,
        )
        fitness.upsertHours(listOf(FitnessHourEntity("steps", 0, 100.0, 0)))
        fitness.upsertSessions(listOf(session("a", "synced")))
        val batch = ImportBatch(
            fitnessHours = listOf(
                FitnessHourEntity("steps", 0, 999.0, 5),
                FitnessHourEntity("steps", 3_600_000, 50.0, 5),
            ),
            activitySessions = listOf(session("a", "imported"), session("b", "imported")),
            activityValues = listOf(
                ActivitySessionValueEntity("b", "steps", 10.0),
                ActivitySessionValueEntity("x", "steps", 1.0),
            ),
            hiddenActivities = listOf(HiddenActivitySessionEntity("b", 7)),
        )
        db.importDao().apply(batch)
        db.importDao().apply(batch)

        assertThat(fitness.allHours().map { it.startMs to it.value }).containsExactly(0L to 100.0, 3_600_000L to 50.0)
        assertThat(fitness.allSessions().associate { it.hcId to it.title })
            .containsExactly("a", "synced", "b", "imported")
        assertThat(fitness.allSessionValues().map { it.sessionId }).containsExactly("b")
        assertThat(fitness.allHidden().map { it.hcId }).containsExactly("b")
    }

    @Test
    fun `HCD-16 health rows are added once, children of missing parents are skipped`() = runTest {
        val record = HealthRecordEntity(
            "w1", "weight", 1, 1, null, null, "scale", null, null, lastModifiedMs = 0, syncedAtMs = 0,
        )
        val sleep = SleepSessionEntity("s1", 0, 10, null, null, null, null, "watch", null, null, 0, 0)
        val batch = ImportBatch(
            healthRecords = listOf(record),
            healthValues = listOf(HealthRecordValueEntity("w1", "kg", 70.0), HealthRecordValueEntity("x", "kg", 1.0)),
            sleepSessions = listOf(sleep),
            sleepStages = listOf(SleepStageEntity("s1", 0, 10, 4), SleepStageEntity("y", 0, 10, 4)),
        )
        db.importDao().apply(batch)
        db.importDao().apply(batch)

        val health = db.healthRecordDao()
        assertThat(health.allRecords().map { it.hcId }).containsExactly("w1")
        assertThat(health.allValues().map { it.recordId }).containsExactly("w1")
        assertThat(health.allSleep().map { it.hcId }).containsExactly("s1")
        assertThat(health.allStages().map { it.sessionId }).containsExactly("s1")
    }

    @Test
    fun `DNT-09 kept daily totals are added once, a day this phone has stays`() = runTest {
        db.privacyDao().upsertTotals(listOf(RetainedDailyTotalEntity("game", 5, 100)))
        val batch = ImportBatch(
            retainedTotals = listOf(RetainedDailyTotalEntity("game", 5, 999), RetainedDailyTotalEntity("game", 6, 50)),
        )
        db.importDao().apply(batch)
        db.importDao().apply(batch)
        assertThat(db.privacyDao().allTotals().map { it.dayEpoch to it.foregroundMs })
            .containsExactly(5L to 100L, 6L to 50L).inOrder()
    }

    @Test
    fun `another phone's sessions are stored once and never shown or rebuilt as this phone's`() = runTest {
        db.usageSessionDao().insertAll(listOf(session(null, 0, 1_000)))
        val other = listOf(session(OTHER, 0, 2_000), session(OTHER, 2_000, 3_000), session(OTHER, 5_000, 6_000))
        val batch = ImportBatch(devices = listOf(DeviceEntity(OTHER, "Pixel 7")), sessions = other)

        assertThat(db.importDao().apply(batch).sessionsAdded).isEqualTo(3)
        assertThat(db.importDao().apply(batch).sessionsAdded).isEqualTo(0) // the same file again adds nothing

        val dao = db.usageSessionDao()
        val total = dao.observeTotalInRange(0, DAY_MS, DAY - 1, DAY + 1, null).first()
        assertThat(total.foregroundMs).isEqualTo(1_000) // only this phone
        assertThat(dao.observeSessionsInRange(0, DAY_MS, DAY - 1, DAY + 1, null).first()).hasSize(1)
        assertThat(dao.latestSessionEnd()).isEqualTo(1_000)
        assertThat(dao.earliestSessionStart()).isEqualTo(0)

        // A refresh from 0 replaces this phone's rows only.
        dao.replaceFrom(0, DAY - 1, listOf(session(null, 0, 500)))
        val stored = dao.sessionsOfDays(DAY, DAY)
        assertThat(stored.filter { it.deviceId == null }.map { it.endMillis }).containsExactly(500L)
        assertThat(stored.count { it.deviceId == OTHER }).isEqualTo(3)
        // The other phone's 2000 piece continues its own 0..2000 piece; this phone's rows never join it.
        assertThat(stored.filter { it.deviceId == OTHER }.map { it.isStart }).containsExactly(true, false, true)
        assertThat(db.importDao().sessionKeysOf(OTHER)).hasSize(3)
    }

    @Test
    fun `a newer export replaces another phone's sessions inside its window only`() = runTest {
        val before = listOf(session(OTHER, 0, 100), session(OTHER, 1_000, 1_100), session(OTHER, 9_000, 9_100))
        db.importDao().apply(ImportBatch(sessions = before))
        val outcome = db.importDao().apply(
            ImportBatch(
                replaceWindows = listOf(SessionWindow(OTHER, 500, 5_000)),
                sessions = listOf(session(OTHER, 1_000, 1_500), session(OTHER, 2_000, 2_100)),
            ),
        )
        assertThat(outcome.sessionsRemoved).isEqualTo(1)
        assertThat(outcome.sessionsAdded).isEqualTo(2)
        val ends = db.usageSessionDao().sessionsOfDays(DAY, DAY).associate { it.startMillis to it.endMillis }
        assertThat(ends).containsExactly(0L, 100L, 1_000L, 1_500L, 2_000L, 2_100L, 9_000L, 9_100L)
    }

    @Test
    fun `REV-08 deleting replaceWindows updates is_start even when batch sessions is empty or narrower`() = runTest {
        val day0 = session(OTHER, DAY_MS - 1_000L, DAY_MS).copy(dayEpoch = 0)
        val day1Cont = session(OTHER, DAY_MS, DAY_MS + 1_000L).copy(dayEpoch = 1)
        val day1End = session(OTHER, 2 * DAY_MS - 1_000L, 2 * DAY_MS).copy(dayEpoch = 1)
        val day2Cont = session(OTHER, 2 * DAY_MS, 2 * DAY_MS + 1_000L).copy(dayEpoch = 2)
        db.importDao().apply(ImportBatch(sessions = listOf(day0, day1Cont, day1End, day2Cont)))

        // Confirm day1Cont and day2Cont initially continue their midnight predecessors.
        assertThat(db.usageSessionDao().sessionsOfDays(1, 2).associate { it.startMillis to it.isStart })
            .containsExactly(DAY_MS, false, 2 * DAY_MS - 1_000L, true, 2 * DAY_MS, false)

        // Delete day 0 with empty batch.sessions: day1Cont must now be marked as a start.
        val emptyBatchOutcome = db.importDao().apply(
            ImportBatch(replaceWindows = listOf(SessionWindow(OTHER, 0L, DAY_MS)), sessions = emptyList()),
        )
        assertThat(emptyBatchOutcome.sessionsRemoved).isEqualTo(1)
        assertThat(db.usageSessionDao().sessionsOfDays(1, 1).first { it.startMillis == DAY_MS }.isStart).isTrue()

        // Delete day 1's second session while batch.sessions only writes to day 0: day2Cont must become a start.
        val narrowerOutcome = db.importDao().apply(
            ImportBatch(
                replaceWindows = listOf(SessionWindow(OTHER, 2 * DAY_MS - 2_000L, 2 * DAY_MS)),
                sessions = listOf(session(OTHER, 100L, 200L).copy(dayEpoch = 0)),
            ),
        )
        assertThat(narrowerOutcome.sessionsRemoved).isEqualTo(1)
        assertThat(db.usageSessionDao().sessionsOfDays(2, 2).single().isStart).isTrue()
    }

    @Test
    fun `REV-08 export snapshot helpers return consistent metadata, fitness and health rows`() = runTest {
        db.importDao().apply(
            ImportBatch(
                devices = listOf(DeviceEntity(OTHER, "Tablet")),
                categories = listOf(CategoryEntity(name = "Social", colorArgb = 1, uid = "cat-1")),
                rules = listOf(ImportedRule(rule("r-1", "TOTAL"), null)),
                fitnessHours = listOf(FitnessHourEntity("steps", 0, 500.0, 1)),
                activitySessions = listOf(
                    ActivitySessionEntity(
                        "hc-1", 0, 1_000, null, 79, "walking", null, "fit", null, 1_000, 1, 1,
                    ),
                ),
                activityValues = listOf(ActivitySessionValueEntity("hc-1", "steps", 100.0)),
                hiddenActivities = listOf(HiddenActivitySessionEntity("hc-1", 2)),
                healthRecords = listOf(
                    HealthRecordEntity(
                        "w1", "weight", 1, 1, null, null, "scale", null, null,
                        lastModifiedMs = 1, syncedAtMs = 1,
                    ),
                ),
                healthValues = listOf(HealthRecordValueEntity("w1", "kg", 70.0)),
                sleepSessions = listOf(
                    SleepSessionEntity("s1", 0, 10, null, null, null, null, "watch", null, null, 1, 1),
                ),
                sleepStages = listOf(SleepStageEntity("s1", 0, 10, 4)),
            ),
        )

        val meta = db.importDao().readExportMetadata()
        val fitness = db.importDao().readFitnessSnapshot()
        val health = db.importDao().readHealthSnapshot()

        assertThat(meta.devices.map { it.id }).containsExactly(OTHER)
        assertThat(meta.categories.map { it.uid }).containsExactly("cat-1")
        assertThat(meta.rules.map { it.uid }).containsExactly("r-1")
        assertThat(fitness.hours.map { it.value }).containsExactly(500.0)
        assertThat(fitness.sessions.map { it.hcId }).containsExactly("hc-1")
        assertThat(fitness.values.map { it.sessionId }).containsExactly("hc-1")
        assertThat(fitness.hidden.map { it.hcId }).containsExactly("hc-1")
        assertThat(health.records.map { it.hcId }).containsExactly("w1")
        assertThat(health.values.map { it.recordId }).containsExactly("w1")
        assertThat(health.sleep.map { it.hcId }).containsExactly("s1")
        assertThat(health.stages.map { it.sessionId }).containsExactly("s1")
    }

    @Test
    fun `categories, apps, goals and entries are added by uid and keep this phone's choices`() = runTest {
        val workId = db.categoryDao().insert(CategoryEntity(name = "Work", colorArgb = 1, uid = "work"))
        db.appDao().insertIgnore(listOf(app("mail", categoryId = workId), app("game")))
        db.appDao().setUserExcluded("mail", false)
        val batch = ImportBatch(
            categories = listOf(CategoryEntity(name = "Play", colorArgb = 2, uid = "play")),
            newApps = listOf(ImportedApp(app("chess"), "play")),
            appCategories = listOf("mail" to "play", "game" to "play"),
            appHidden = listOf("mail" to true, "game" to true),
            rules = listOf(
                ImportedRule(rule("r1", "CATEGORY"), "play"),
                ImportedRule(rule("r2", "CATEGORY"), "gone"),
                ImportedRule(rule("r3", "TOTAL"), null),
            ),
            goalEntries = listOf(GoalEntryEntity(uid = "e1", ruleUid = "r3", day = DAY, loggedAtMs = 1, amount = 1)),
        )

        val first = db.importDao().apply(batch)
        assertThat(listOf(first.categoriesAdded, first.appsAdded, first.rulesAdded, first.entriesAdded))
            .containsExactly(1, 1, 3, 1).inOrder()
        val again = db.importDao().apply(batch)
        assertThat(listOf(again.categoriesAdded, again.appsAdded, again.rulesAdded, again.entriesAdded))
            .containsExactly(0, 0, 0, 0).inOrder()

        val playId = db.importDao().categoryIdOf("play")
        val apps = db.appDao().all().associateBy { it.packageName }
        assertThat(apps.getValue("mail").categoryId).isEqualTo(workId) // kept
        assertThat(apps.getValue("mail").userExcluded).isFalse() // kept
        assertThat(apps.getValue("game").categoryId).isEqualTo(playId)
        assertThat(apps.getValue("game").userExcluded).isTrue()
        assertThat(apps.getValue("chess").categoryId).isEqualTo(playId)
        val rules = db.usageRuleDao().all().associateBy { it.uid }
        assertThat(rules.getValue("r1").targetCategoryId).isEqualTo(playId)
        assertThat(rules.getValue("r2").targetCategoryId).isNull()
        assertThat(rules.getValue("r2").enabled).isFalse() // a draft, as CAT-07 leaves it
        assertThat(rules.getValue("r3").enabled).isTrue()
        assertThat(db.importDao().goalEntryUids()).containsExactly("e1")
    }

    @Test
    fun `a combined goal's links are written only when both goals exist, and only once`() = runTest {
        val batch = ImportBatch(
            rules = listOf(
                ImportedRule(rule("steps", "FITNESS"), null),
                ImportedRule(rule("either", "COMBINED"), null),
            ),
            ruleParts = listOf(
                RulePartEntity("either", "steps", 0),
                RulePartEntity("either", "missing", 1), // not in the file nor here: no link, no error
            ),
        )
        db.importDao().apply(batch)
        db.importDao().apply(batch)

        assertThat(db.usageRuleDao().allParts().map { it.partUid }).containsExactly("steps")
    }

    @Test
    fun `results, achievements and groups keep what this phone has, and importing twice adds nothing`() = runTest {
        val categoryId = db.importDao().insertCategories(
            listOf(CategoryEntity(name = "Social", colorArgb = 0, uid = "cat")),
        )
            .single()
        db.importDao().insertRule(rule("walk", "FITNESS"))
        db.ruleResultDao().insertNew(listOf(result("walk", "MET")))
        db.achievementDao().insertNew(listOf(achievement("mine", "RULE", ruleUid = "walk")))
        db.goalGroupDao().saveGroup(GoalGroupEntity("g1", "Mine", null, 1), emptyList())
        val batch = ImportBatch(
            ruleResults = listOf(result("walk", "NOT_MET"), result("gone", "OVER")),
            achievements = listOf(
                ImportedAchievement(achievement("theirs", "RULE", ruleUid = "walk")), // same key as "mine"
                ImportedAchievement(achievement("cat", "CATEGORY"), categoryUid = "cat"),
                ImportedAchievement(achievement("lost", "CATEGORY", threshold = 7), categoryUid = "unknown"),
            ),
            goalGroups = listOf(
                ImportedGroup(GoalGroupEntity("g1", "Theirs", null, 2), listOf("walk")),
                ImportedGroup(GoalGroupEntity("g2", "Evening", null, 3), listOf("walk", "missing")),
            ),
        )
        db.importDao().apply(batch)
        db.importDao().apply(batch)

        val results = db.ruleResultDao().all().associate { it.ruleUid to it.status }
        assertThat(results).containsExactly("walk", "MET", "gone", "OVER")
        val achievements = db.achievementDao().all().associateBy { it.uid }
        assertThat(achievements.keys).containsExactly("mine", "cat")
        assertThat(achievements.getValue("cat").scopeRef).isEqualTo(categoryId.toString())
        assertThat(
            db.goalGroupDao().allGroups().associate {
                it.uid to it.name
            },
        ).containsExactly("g1", "Mine", "g2", "Evening")
        assertThat(db.goalGroupDao().allMembers()).containsExactly(GoalGroupMemberEntity("g2", "walk"))
    }

    private fun result(uid: String, status: String) =
        RuleResultEntity(uid, "PERIOD", DAY, DAY, status, 1, 1, null, "{}", "FINAL", 0)

    private fun achievement(uid: String, scope: String, ruleUid: String = "", threshold: Int = 3) = AchievementEntity(
        uid = uid,
        kind = "PERFECT_DAYS",
        ruleUid = ruleUid,
        ruleName = null,
        scope = scope,
        scopeRef = "",
        scopeName = null,
        threshold = threshold,
        earnedDay = DAY,
        earnedAtMs = 0,
        source = "FINAL",
        celebrated = true,
    )

    private fun session(device: String?, start: Long, end: Long) =
        UsageSessionEntity(packageName = "duo", startMillis = start, endMillis = end, dayEpoch = DAY, deviceId = device)

    private fun app(pkg: String, categoryId: Long? = null) = AppEntity(
        packageName = pkg,
        label = pkg,
        systemCategory = "UNDEFINED",
        isInstalled = true,
        excludedByDefault = false,
        categoryId = categoryId,
        firstSeenMillis = 0,
    )

    private fun rule(uid: String, targetType: String) =
        UsageRuleEntity(uid = uid, targetType = targetType, type = "LIMIT", minutesPerDay = 60)

    private companion object {
        const val OTHER = "other-phone"
        const val DAY = 0L
        const val DAY_MS = 86_400_000L
    }
}
