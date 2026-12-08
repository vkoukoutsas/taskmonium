package com.vkoukoutsas.taskmonium.core.database

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.dao.PrivacyDao
import com.vkoukoutsas.taskmonium.core.database.entity.AchievementEntity
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalGroupEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalGroupMemberEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HiddenActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RuleResultEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UnlockEventEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.database.migration.ALL_MIGRATIONS
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/**
 * INFRA-14 on the JVM (Robolectric's SQLite): builds a populated **v1** database file from the exported
 * `schemas/.../1.json` (tables, indices and Room's identity hash), then opens it with the current Room database and
 * its migrations, exactly like an app update does. Room runs the migration and validates every table against the
 * current schema, so a mismatch fails here. The instrumented MigrationTest repeats this on a device after the TRK-09
 * freeze. (MigrationTestHelper itself can't be used here: it rejects Windows paths.)
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
@Suppress("LargeClass") // one test per schema step, sharing the same helpers
class MigrationJvmTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var file: File

    @Before
    fun setUp() {
        file = context.getDatabasePath(DB_NAME).also {
            it.parentFile?.mkdirs()
            it.delete()
        }
    }

    @After
    fun tearDown() {
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun `1 to 2 keeps history and types every rule target`() = runTest {
        createV1 { db ->
            db.insertOrThrow("categories", null, category(id = 7, name = "Social"))
            db.insertOrThrow("apps", null, app("insta", categoryId = 7))
            db.insertOrThrow("apps", null, app("duo", categoryId = null))
            repeat(3) { i -> db.insertOrThrow("usage_sessions", null, session("insta", start = i * 1_000L)) }
            db.insertOrThrow("usage_rules", null, rule(1, "APP", "insta", "LIMIT", 20))
            db.insertOrThrow("usage_rules", null, rule(2, "CATEGORY", "7", "MIN_GOAL", 60))
            db.insertOrThrow("usage_rules", null, rule(3, "CATEGORY", "99", "LIMIT", 30)) // category deleted
            db.insertOrThrow("usage_rules", null, rule(4, "TOTAL", null, "MAX_GOAL", 180))
            db.insertOrThrow("usage_rules", null, rule(5, "APP", null, "LIMIT", 10)) // corrupt: no package
        }

        withMigratedRoom { room ->
            assertThat(room.appDao().observeAll().first()).hasSize(2)
            assertThat(room.usageSessionDao().observeFirstDay().first()).isEqualTo(DAY.toEpochDay())
            assertThat(room.categoryDao().count()).isEqualTo(1)

            val rules = room.usageRuleDao().observeAll().first().associateBy { it.id }
            assertThat(rules.getValue(1).targetPackage).isEqualTo("insta")
            assertThat(rules.getValue(1).enabled).isTrue()
            assertThat(rules.getValue(2).targetCategoryId).isEqualTo(7)
            assertThat(rules.getValue(2).enabled).isTrue()
            assertThat(rules.getValue(3).targetCategoryId).isNull()
            assertThat(rules.getValue(3).enabled).isFalse() // a draft, never an enabled rule without a target
            assertThat(rules.getValue(4).targetType).isEqualTo("TOTAL")
            assertThat(rules.getValue(4).enabled).isTrue()
            assertThat(rules.getValue(5).enabled).isFalse()
            assertThat(rules.values.map { it.uid }.toSet()).hasSize(5)
            assertThat(rules.values.all { UUID_REGEX.matches(it.uid) }).isTrue()

            // The new FK works: CAT-07 disables the category's rules and the apps become Uncategorized.
            room.categoryDao().deleteWithRules(7, "Social", deleteRules = false)
            val social = room.usageRuleDao().observeAll().first().first { it.id == 2L }
            assertThat(social.enabled).isFalse()
            assertThat(social.targetCategoryId).isNull()
            assertThat(social.targetLabel).isEqualTo("Social")
            assertThat(room.appDao().observeAll().first().map { it.categoryId }).containsExactly(null, null)
        }
    }

    @Test
    fun `2 to 3 makes existing rules daily and keeps everything else`() = runTest {
        createVersion(2) { db ->
            db.insertOrThrow("categories", null, category(id = 7, name = "German learning"))
            db.insertOrThrow(
                "usage_rules",
                null,
                ContentValues().apply {
                    put("id", 1)
                    put("uid", "u-1")
                    put("target_type", "CATEGORY")
                    put("target_category_id", 7)
                    put("target_label", "German learning")
                    put("type", "MIN_GOAL")
                    put("minutes_per_day", 120)
                    put("active_days_mask", 0b0011111)
                    put("enabled", 1)
                },
            )
            repeat(2) { i -> db.insertOrThrow("usage_sessions", null, session("duo", start = i * 1_000L)) }
        }
        withMigratedRoom { room ->
            val rule = room.usageRuleDao().observeAll().first().single()
            assertThat(rule.periodType).isEqualTo("DAY")
            assertThat(rule.periodStart).isNull()
            assertThat(rule.uid).isEqualTo("u-1")
            assertThat(rule.targetCategoryId).isEqualTo(7)
            assertThat(rule.minutesPerDay).isEqualTo(120)
            assertThat(rule.activeDaysMask).isEqualTo(0b0011111)
            assertThat(room.usageSessionDao().observeFirstDay().first()).isEqualTo(DAY.toEpochDay())
        }
    }

    @Test
    fun `3 to 4 makes existing rules screen time and adds empty fitness tables`() = runTest {
        createVersion(3) { db ->
            db.insertOrThrow("categories", null, category(id = 7, name = "German learning"))
            db.insertOrThrow(
                "usage_rules",
                null,
                ContentValues().apply {
                    put("id", 1)
                    put("uid", "u-1")
                    put("target_type", "CATEGORY")
                    put("target_category_id", 7)
                    put("type", "MIN_GOAL")
                    put("minutes_per_day", 600)
                    put("active_days_mask", 0b1111111)
                    put("enabled", 1)
                    put("period_type", "WEEK")
                },
            )
            repeat(3) { i -> db.insertOrThrow("usage_sessions", null, session("duo", start = i * 1_000L)) }
        }
        withMigratedRoom { room ->
            val rule = room.usageRuleDao().observeAll().first().single()
            assertThat(rule.metric).isEqualTo("SCREEN_TIME")
            assertThat(rule.targetActivity).isNull()
            assertThat(rule.periodType).isEqualTo("WEEK")
            assertThat(rule.minutesPerDay).isEqualTo(600)
            assertThat(rule.uid).isEqualTo("u-1")
            assertThat(room.usageSessionDao().observeFirstDay().first()).isEqualTo(DAY.toEpochDay())
            assertThat(room.fitnessDao().hourCount()).isEqualTo(0)
            assertThat(room.fitnessDao().sessionCount()).isEqualTo(0)
        }
    }

    @Test
    fun `4 to 5 keeps rules and fitness data and adds an empty entries table`() = runTest {
        createVersion(4) { db ->
            db.insertOrThrow(
                "usage_rules",
                null,
                ContentValues().apply {
                    put("id", 1)
                    put("uid", "u-1")
                    put("target_type", "FITNESS")
                    put("type", "MIN_GOAL")
                    put("minutes_per_day", 8000)
                    put("active_days_mask", 0b1111111)
                    put("enabled", 1)
                    put("period_type", "DAY")
                    put("metric", "STEPS")
                },
            )
            db.insertOrThrow(
                "fitness_hourly",
                null,
                ContentValues().apply {
                    put("metric", "steps")
                    put("start_ms", 0)
                    put("value", 1234.0)
                    put("synced_at_ms", 1)
                },
            )
            repeat(2) { i -> db.insertOrThrow("usage_sessions", null, session("duo", start = i * 1_000L)) }
        }
        withMigratedRoom { room ->
            val rule = room.usageRuleDao().observeAll().first().single()
            assertThat(rule.metric).isEqualTo("STEPS")
            assertThat(rule.minutesPerDay).isEqualTo(8000)
            assertThat(rule.customKind).isNull()
            assertThat(rule.customStep).isEqualTo(1)
            assertThat(rule.reminderMinute).isNull()
            assertThat(rule.archivedAt).isNull()
            assertThat(room.fitnessDao().hourCount()).isEqualTo(1)
            assertThat(room.usageSessionDao().observeFirstDay().first()).isEqualTo(DAY.toEpochDay())
            assertThat(room.goalEntryDao().count("u-1")).isEqualTo(0)
        }
    }

    /** ARCH-03 C: the stored flag gives the same opens the per-row sub-query gave, across midnight too. */
    @Test
    fun `5 to 6 marks continued pieces and keeps every session and open`() = runTest {
        val day = DAY.toEpochDay()
        val midnight = (day + 1) * DAY_MS
        createVersion(5) { db ->
            db.insertOrThrow("usage_sessions", null, piece("a", midnight - 20 * MIN_MS, midnight - 10 * MIN_MS, day))
            db.insertOrThrow("usage_sessions", null, piece("a", midnight - 10 * MIN_MS, midnight, day)) // cutoff
            db.insertOrThrow("usage_sessions", null, piece("a", midnight, midnight + MIN_MS, day + 1)) // midnight
            db.insertOrThrow("usage_sessions", null, piece("a", midnight + 2 * MIN_MS, midnight + 3 * MIN_MS, day + 1))
            db.insertOrThrow("usage_sessions", null, piece("b", midnight - 10 * MIN_MS, midnight, day))
            db.insertOrThrow("usage_sessions", null, piece("c", midnight, midnight + MIN_MS, day + 1)) // other app
        }
        withMigratedRoom { room ->
            val flags = room.openHelper.readableDatabase
                .query("SELECT package_name, start_ms, is_start FROM usage_sessions ORDER BY package_name, start_ms")
                .use { c ->
                    buildList { while (c.moveToNext()) add("${c.getString(0)}@${c.getLong(1)}=${c.getInt(2)}") }
                }
            assertThat(flags).containsExactly(
                "a@${midnight - 20 * MIN_MS}=1",
                "a@${midnight - 10 * MIN_MS}=0",
                "a@$midnight=0",
                "a@${midnight + 2 * MIN_MS}=1",
                "b@${midnight - 10 * MIN_MS}=1",
                "c@$midnight=1",
            ).inOrder()
            val dao = room.usageSessionDao()
            val both = dao.observeTotalInRange(day * DAY_MS, (day + 2) * DAY_MS, day - 1, day + 2, null).first()
            assertThat(both.sessionCount).isEqualTo(4) // a twice, b, c
            assertThat(both.foregroundMs).isEqualTo(33 * MIN_MS)
            val second = dao.observeTotalInRange(midnight, (day + 2) * DAY_MS, day, day + 2, "a").first()
            assertThat(second.sessionCount).isEqualTo(1) // the midnight piece continues, only 00:02 opens
        }
    }

    /** HCD-01: additive. Sessions keep every value and get empty new columns; the new tables start empty. */
    @Test
    fun `6 to 7 keeps fitness data and adds empty health tables`() = runTest {
        createVersion(6) { db ->
            db.insertOrThrow(
                "activity_sessions",
                null,
                ContentValues().apply {
                    put("hc_id", "ride")
                    put("start_ms", 1_000)
                    put("end_ms", 3_601_000)
                    put("zone_offset_s", 3600)
                    put("hc_type", 8)
                    put("activity", "biking")
                    put("title", "Morning ride")
                    put("source_package", "com.watch")
                    put("active_ms", 3_600_000)
                    put("last_modified_ms", 5)
                    put("synced_at_ms", 6)
                },
            )
            db.insertOrThrow(
                "activity_session_values",
                null,
                ContentValues().apply {
                    put("session_id", "ride")
                    put("metric", "steps")
                    put("value", 120.0)
                },
            )
            db.insertOrThrow(
                "fitness_hourly",
                null,
                ContentValues().apply {
                    put("metric", "steps")
                    put("start_ms", 0)
                    put("value", 1234.0)
                    put("synced_at_ms", 1)
                },
            )
            db.insertOrThrow("usage_sessions", null, session("duo", start = 0))
        }
        withMigratedRoom { room ->
            val row = room.fitnessDao().observeSession("ride").first()!!
            assertThat(row.session.title).isEqualTo("Morning ride")
            assertThat(row.session.activeMs).isEqualTo(3_600_000)
            assertThat(row.steps).isEqualTo(120.0)
            assertThat(row.session.endZoneOffsetSeconds).isNull()
            assertThat(row.session.notes).isNull()
            assertThat(row.session.hasRoute).isFalse()
            assertThat(row.session.deletedInHcMs).isNull()
            assertThat(room.fitnessDao().hourCount()).isEqualTo(1)
            assertThat(room.usageSessionDao().observeFirstDay().first()).isEqualTo(DAY.toEpochDay())
            val db = room.openHelper.readableDatabase
            V7_TABLES.forEach { table ->
                db.query("SELECT COUNT(*) FROM $table").use { c ->
                    c.moveToFirst()
                    assertThat(c.getInt(0)).isEqualTo(0)
                }
            }
        }
    }

    /** DATA-06: every category gets its own UUID; names, colors, order and app assignments stay. */
    @Test
    fun `7 to 8 gives every category a unique uid and keeps everything else`() = runTest {
        createVersion(7) { db ->
            db.insertOrThrow("categories", null, category(id = 7, name = "Social"))
            db.insertOrThrow("categories", null, category(id = 9, name = "Work"))
            db.insertOrThrow("apps", null, app("insta", categoryId = 7))
            db.insertOrThrow("usage_sessions", null, session("insta", start = 0))
        }
        withMigratedRoom { room ->
            val categories = room.categoryDao().all()
            assertThat(categories.map { it.name }).containsExactly("Social", "Work")
            assertThat(categories.map { it.colorArgb }.toSet()).containsExactly(0xFF1E88E5)
            assertThat(categories.all { UUID_REGEX.matches(it.uid) }).isTrue()
            assertThat(categories.map { it.uid }.toSet()).hasSize(2)
            assertThat(room.appDao().all().single().categoryId).isEqualTo(7)
            assertThat(room.usageSessionDao().observeFirstDay().first()).isEqualTo(DAY.toEpochDay())

            // A new category gets its own uid, and an edit keeps it.
            val id = room.categoryDao().insert(CategoryEntity(name = "Games", colorArgb = 1))
            val uid = room.categoryDao().uidOf(id)!!
            room.categoryDao().upsert(CategoryEntity(id = id, name = "Play", colorArgb = 2, uid = uid))
            assertThat(room.categoryDao().all().single { it.id == id }.uid).isEqualTo(uid)
        }
    }

    /** DATA-08 / DATA-09a: every stored session becomes this phone's; opens, totals and categories are unchanged. */
    @Test
    fun `8 to 9 makes every session this phone's and adds an empty devices table`() = runTest {
        val day = DAY.toEpochDay()
        createVersion(8) { db ->
            db.insertOrThrow("usage_sessions", null, session("duo", start = 0))
            db.insertOrThrow("usage_sessions", null, session("duo", start = 500)) // continues the first
            db.execSQL("UPDATE usage_sessions SET is_start = 0 WHERE start_ms = 500")
            db.insertOrThrow("categories", null, category(id = 7, name = "Social").apply { put("uid", "u-7") })
        }
        withMigratedRoom { room ->
            val sessions = room.usageSessionDao().sessionsOfDays(day, day)
            assertThat(sessions.map { it.deviceId }).containsExactly(null, null)
            assertThat(sessions.map { it.isStart }).containsExactly(true, false).inOrder()
            val total = room.usageSessionDao().observeTotalInRange(0, DAY_MS, day - 1, day + 1, null).first()
            assertThat(total.foregroundMs).isEqualTo(1_000)
            assertThat(total.sessionCount).isEqualTo(1)
            assertThat(room.deviceDao().all()).isEmpty()
            assertThat(room.categoryDao().all().single().uid).isEqualTo("u-7")
            // Two local rows may share a start (NULLs are distinct in the unique index): ingestion never relied on it.
            room.usageSessionDao().insertAll(listOf(sessions.first().copy(id = 0)))
            assertThat(room.usageSessionDao().sessionsOfDays(day, day)).hasSize(3)
        }
    }

    /** CMB-01: existing goals keep every value, are not part-only and have no parts; parts link and cascade. */
    @Test
    fun `9 to 10 keeps every goal and adds an empty parts table that links goals`() = runTest {
        createVersion(9) { db ->
            db.insertOrThrow(
                "usage_rules",
                null,
                ContentValues().apply {
                    put("id", 1)
                    put("uid", "u-1")
                    put("target_type", "FITNESS")
                    put("type", "MIN_GOAL")
                    put("minutes_per_day", 5000)
                    put("active_days_mask", 0b0011111)
                    put("enabled", 1)
                    put("period_type", "DAY")
                    put("metric", "STEPS")
                },
            )
            db.insertOrThrow(
                "usage_rules",
                null,
                ContentValues().apply {
                    put("id", 2)
                    put("uid", "u-2")
                    put("target_type", "TOTAL")
                    put("type", "MIN_GOAL")
                    put("minutes_per_day", 30)
                    put("active_days_mask", 0b1111111)
                    put("enabled", 1)
                },
            )
        }
        withMigratedRoom { room ->
            val dao = room.usageRuleDao()
            val rules = dao.all()
            assertThat(rules.map { it.uid }).containsExactly("u-1", "u-2").inOrder()
            assertThat(rules.map { it.partOnly }).containsExactly(false, false)
            assertThat(rules.first().minutesPerDay).isEqualTo(5000)
            assertThat(rules.first().activeDaysMask).isEqualTo(0b0011111)
            assertThat(dao.allParts()).isEmpty()
            // The new table links by uid and cascades: deleting a part's goal pauses the combined goal.
            val combined = UsageRuleEntity(
                uid = "c-1",
                targetType = "COMBINED",
                type = "MIN_GOAL",
                minutesPerDay = 100,
                metric = "COMBINED",
            )
            dao.upsertCombined(combined, listOf("u-1", "u-2"))
            assertThat(dao.allParts().map { it.partUid }).containsExactly("u-1", "u-2").inOrder()
            dao.deleteWithEntries(1)
            assertThat(dao.allParts().map { it.partUid }).containsExactly("u-2")
            assertThat(dao.all().single { it.uid == "c-1" }.enabled).isFalse()
        }
    }

    /** GOAL-10 / CMB-07: goals keep every value with no repeat count and no creation time; results start empty. */
    @Test
    @Suppress("LongMethod") // one upgrade, checked column by column
    fun `10 to 11 keeps every goal and its parts and adds an empty results table`() = runTest {
        createVersion(10) { db ->
            db.insertOrThrow(
                "usage_rules",
                null,
                ContentValues().apply {
                    put("id", 1)
                    put("uid", "u-1")
                    put("target_type", "FITNESS")
                    put("type", "MIN_GOAL")
                    put("minutes_per_day", 5000)
                    put("active_days_mask", 0b0011111)
                    put("enabled", 1)
                    put("period_type", "WEEK")
                    put("metric", "STEPS")
                    put("part_only", 1)
                },
            )
            db.insertOrThrow(
                "usage_rules",
                null,
                ContentValues().apply {
                    put("id", 2)
                    put("uid", "c-1")
                    put("target_type", "COMBINED")
                    put("type", "MIN_GOAL")
                    put("minutes_per_day", 100)
                    put("active_days_mask", 0b1111111)
                    put("enabled", 0)
                    put("metric", "COMBINED")
                },
            )
            db.insertOrThrow(
                "rule_parts",
                null,
                ContentValues().apply {
                    put("combined_uid", "c-1")
                    put("part_uid", "u-1")
                    put("position", 0)
                },
            )
        }
        withMigratedRoom { room ->
            val rules = room.usageRuleDao().all()
            assertThat(rules.map { it.uid }).containsExactly("u-1", "c-1").inOrder()
            assertThat(rules.first().periodType).isEqualTo("WEEK")
            assertThat(rules.first().partOnly).isTrue()
            assertThat(rules.map { it.repeatUnit }).containsExactly(null, null)
            assertThat(rules.map { it.repeatCount }).containsExactly(null, null)
            assertThat(rules.map { it.createdAtMs }).containsExactly(null, null)
            assertThat(room.usageRuleDao().allParts().single().partUid).isEqualTo("u-1")
            val results = room.ruleResultDao()
            assertThat(results.count()).isEqualTo(0)
            // A final result is written once: a second write of the same window is ignored, a recalculation replaces.
            val first = result("u-1", status = "MET")
            results.insertNew(listOf(first))
            results.insertNew(listOf(first.copy(status = "NOT_MET")))
            assertThat(results.all().single().status).isEqualTo("MET")
            results.replace(listOf(first.copy(status = "NOT_MET", source = "RECALC")))
            assertThat(results.all().single().status).isEqualTo("NOT_MET")
            // Results outlive the goal.
            room.usageRuleDao().deleteWithEntries(1)
            assertThat(results.count()).isEqualTo(1)
        }
    }

    /** ACH-01 / ACH-07: goals and results are kept; achievements and groups start empty and behave as designed. */
    @Test
    @Suppress("LongMethod") // one upgrade, checked table by table
    fun `11 to 12 keeps goals and results and adds achievements and goal groups`() = runTest {
        createVersion(11) { db ->
            db.insertOrThrow(
                "usage_rules",
                null,
                ContentValues().apply {
                    put("id", 1)
                    put("uid", "u-1")
                    put("target_type", "CUSTOM")
                    put("type", "MIN_GOAL")
                    put("minutes_per_day", 1)
                    put("active_days_mask", 0b1111111)
                    put("enabled", 1)
                    put("period_type", "WEEK")
                    put("metric", "CUSTOM_COUNT")
                    put("repeat_unit", "DAY")
                    put("repeat_count", 5)
                    put("created_at_ms", 42)
                },
            )
            db.insertOrThrow(
                "rule_results",
                null,
                ContentValues().apply {
                    put("rule_uid", "u-1")
                    put("unit", "DAY")
                    put("window_start_day", 20_000)
                    put("window_end_day", 20_000)
                    put("status", "MET")
                    put("amount", 1)
                    put("target", 1)
                    put("definition", "{}")
                    put("source", "BACKFILL")
                    put("computed_at_ms", 1)
                },
            )
        }
        withMigratedRoom { room ->
            val rule = room.usageRuleDao().all().single()
            assertThat(rule.repeatUnit).isEqualTo("DAY")
            assertThat(rule.repeatCount).isEqualTo(5)
            assertThat(rule.createdAtMs).isEqualTo(42)
            assertThat(room.ruleResultDao().all().single().status).isEqualTo("MET")

            // Achievements: earned once (A1), also when "none" is part of the key.
            val achievements = room.achievementDao()
            assertThat(achievements.all()).isEmpty()
            val perfectDays = achievement("a-1", kind = "PERFECT_DAYS", ruleUid = "", scope = "TOTAL")
            val completions = achievement("a-2", kind = "COMPLETIONS", ruleUid = "u-1", scope = "RULE")
            assertThat(achievements.insertNew(listOf(perfectDays, completions))).doesNotContain(-1L)
            assertThat(achievements.insertNew(listOf(perfectDays.copy(uid = "a-3")))).containsExactly(-1L)
            assertThat(achievements.all().map { it.uid }).containsExactly("a-1", "a-2")
            assertThat(achievements.uncelebrated()).hasSize(2)
            achievements.markCelebrated(listOf("a-1"))
            assertThat(achievements.uncelebrated().map { it.uid }).containsExactly("a-2")

            // Groups: members cascade with the group and with the goal; achievements outlive the goal.
            val groups = room.goalGroupDao()
            groups.saveGroup(
                GoalGroupEntity("g-1", "Morning routine", null, 1),
                listOf(GoalGroupMemberEntity("g-1", "u-1")),
            )
            assertThat(groups.observeMembers().first().single().ruleUid).isEqualTo("u-1")
            room.usageRuleDao().deleteWithEntries(1)
            assertThat(groups.observeMembers().first()).isEmpty()
            assertThat(groups.observeGroups().first().single().name).isEqualTo("Morning routine")
            assertThat(achievements.all()).hasSize(2)
            groups.deleteGroup("g-1")
            assertThat(groups.observeGroups().first()).isEmpty()
        }
    }

    @Test
    fun `12 to 13 keeps sessions and adds empty policy and totals tables`() = runTest {
        createVersion(12) { db -> db.insertOrThrow("usage_sessions", null, piece("duo", 0, 60_000, 0)) }
        withMigratedRoom { room ->
            val privacy = room.privacyDao()
            assertThat(privacy.policies()).isEmpty()
            assertThat(privacy.allTotals()).isEmpty()
            privacy.keepDailyTotals("duo", now = 100_000)
            assertThat(privacy.allTotals().single().foregroundMs).isEqualTo(60_000)
            assertThat(privacy.policyOf("duo")?.mode).isEqualTo(PrivacyDao.DAILY_TOTALS)
            assertThat(room.usageSessionDao().latestSessionEnd()).isNull()
        }
    }

    @Test
    fun `13 to 14 keeps policies and adds the unlock table`() = runTest {
        createVersion(13) { db -> db.insertOrThrow("usage_sessions", null, piece("duo", 0, 60_000, 0)) }
        withMigratedRoom { room ->
            val unlocks = room.unlockEventDao()
            assertThat(unlocks.observeCount(0, Long.MAX_VALUE).first()).isEqualTo(0)
            unlocks.insert(listOf(UnlockEventEntity(10), UnlockEventEntity(20), UnlockEventEntity(10)))
            assertThat(unlocks.observeCount(0, 15).first()).isEqualTo(1)
            assertThat(unlocks.observeCount(0, 21).first()).isEqualTo(2)
            assertThat(room.usageSessionDao().latestSessionEnd()).isEqualTo(60_000)
        }
    }

    @Test
    fun `14 to 15 keeps sessions and adds the hidden-session table`() = runTest {
        createVersion(14) { db -> db.insertOrThrow("usage_sessions", null, piece("duo", 0, 60_000, 0)) }
        withMigratedRoom { room ->
            val fitness = room.fitnessDao()
            assertThat(fitness.observeHiddenSessions().first()).isEmpty()
            fitness.hide(HiddenActivitySessionEntity("hc-1", hiddenAtMs = 1))
            assertThat(fitness.observeIsHidden("hc-1").first()).isTrue()
            assertThat(room.usageSessionDao().latestSessionEnd()).isEqualTo(60_000)
        }
    }

    @Test
    fun `a v1 database migrates through every version to the latest`() = runTest {
        createV1 { db ->
            db.insertOrThrow("usage_rules", null, rule(1, "TOTAL", null, "LIMIT", 180))
            db.insertOrThrow("usage_sessions", null, session("duo", start = 0))
            db.insertOrThrow("usage_sessions", null, session("duo", start = 500)) // continues the first
        }
        withMigratedRoom { room ->
            val rule = room.usageRuleDao().observeAll().first().single()
            assertThat(rule.metric).isEqualTo("SCREEN_TIME")
            assertThat(rule.periodType).isEqualTo("DAY")
            assertThat(rule.customStep).isEqualTo(1)
            assertThat(rule.partOnly).isFalse()
            assertThat(rule.repeatUnit).isNull()
            assertThat(room.ruleResultDao().count()).isEqualTo(0)
            assertThat(room.usageRuleDao().allParts()).isEmpty()
            val day = DAY.toEpochDay()
            val total = room.usageSessionDao().observeTotalInRange(0, DAY_MS, day - 1, day + 1, null).first()
            assertThat(total.foregroundMs).isEqualTo(1_000)
            assertThat(total.sessionCount).isEqualTo(1)
        }
    }

    /**
     * INFRA-14: a v1 backup restored onto the current app, then the first ingestion writes into it through the same
     * DAO calls UsageIngestor makes (`latestSessionEnd`, `replaceFrom`, `upsertMetadata`): old history stays, the new
     * day is stored once, and the user's category choice survives the metadata refresh.
     */
    @Test
    fun `a restored v1 database takes the first ingestion without losing history or choices`() = runTest {
        val day = DAY.toEpochDay()
        val nextDay = day + 1
        createV1 { db ->
            db.insertOrThrow("categories", null, category(id = 7, name = "Social"))
            db.insertOrThrow("apps", null, app("insta", categoryId = 7))
            db.insertOrThrow("usage_sessions", null, piece("insta", day * DAY_MS, day * DAY_MS + 30 * MIN_MS, day))
        }

        withMigratedRoom { room ->
            val sessions = room.usageSessionDao()
            // No checkpoint after a restore: the ingestor starts from the latest stored session.
            assertThat(sessions.latestSessionEnd()).isEqualTo(day * DAY_MS + 30 * MIN_MS)
            val cutoff = nextDay * DAY_MS
            val fresh = listOf(
                UsageSessionEntity(
                    packageName = "insta",
                    startMillis = cutoff,
                    endMillis = cutoff + 10 * MIN_MS,
                    dayEpoch = nextDay,
                ),
                UsageSessionEntity(
                    packageName = "duo",
                    startMillis = cutoff + HOUR_MS,
                    endMillis = cutoff + HOUR_MS + 5 * MIN_MS,
                    dayEpoch = nextDay,
                ),
            )
            assertThat(sessions.replaceFrom(cutoff, nextDay, fresh)).isTrue()
            assertThat(sessions.replaceFrom(cutoff, nextDay, fresh)).isFalse() // a retry changes nothing
            room.appDao().upsertMetadata(
                listOf("insta", "duo").map {
                    AppEntity(
                        it,
                        it.uppercase(),
                        "SOCIAL",
                        isInstalled = true,
                        excludedByDefault = false,
                        firstSeenMillis = cutoff,
                    )
                },
            )

            val stored = sessions.sessionsOfDays(day, nextDay)
            assertThat(stored.map { it.packageName to it.dayEpoch })
                .containsExactly("insta" to day, "insta" to nextDay, "duo" to nextDay)
            val apps = room.appDao().observeAll().first().associateBy { it.packageName }
            assertThat(apps.getValue("insta").categoryId).isEqualTo(7) // the user's choice from v1
            assertThat(apps.getValue("insta").label).isEqualTo("INSTA") // metadata refreshed
            assertThat(apps.getValue("duo").categoryId).isNull()
        }
    }

    @Test
    fun `an empty v1 database migrates`() = runTest {
        createV1 { }
        withMigratedRoom { room -> assertThat(room.usageRuleDao().observeAll().first()).isEmpty() }
    }

    private fun result(uid: String, status: String) = RuleResultEntity(
        ruleUid = uid,
        unit = "PERIOD",
        windowStartDay = 20_000,
        windowEndDay = 20_006,
        status = status,
        amount = 40_000,
        target = 35_000,
        metByPartUid = null,
        definition = "{}",
        source = "FINAL",
        computedAtMs = 1,
    )

    private fun achievement(uid: String, kind: String, ruleUid: String, scope: String) = AchievementEntity(
        uid = uid,
        kind = kind,
        ruleUid = ruleUid,
        ruleName = null,
        scope = scope,
        scopeRef = "",
        scopeName = null,
        threshold = 1,
        earnedDay = 20_000,
        earnedAtMs = 1,
        source = "BACKFILL",
        celebrated = false,
    )

    private fun createV1(populate: (SQLiteDatabase) -> Unit) = createVersion(1, populate)

    /** A file as that app version left it: its tables + indices, Room's identity hash, user_version. */
    private fun createVersion(version: Int, populate: (SQLiteDatabase) -> Unit) {
        val schema = JSONObject(File(SCHEMAS, "$version.json").readText()).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) {
                    db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.version = version
            populate(db)
        }
    }

    private suspend fun withMigratedRoom(block: suspend (TaskmoniumDatabase) -> Unit) {
        val room = Room.databaseBuilder(context, TaskmoniumDatabase::class.java, DB_NAME)
            .addMigrations(*ALL_MIGRATIONS)
            .build()
        try {
            block(room)
        } finally {
            room.close()
        }
    }

    private fun category(id: Long, name: String) = ContentValues().apply {
        put("id", id)
        put("name", name)
        put("color_argb", 0xFF1E88E5)
        put("sort_order", 0)
    }

    private fun app(pkg: String, categoryId: Long?) = ContentValues().apply {
        put("package_name", pkg)
        put("label", pkg)
        put("system_category", "UNDEFINED")
        put("is_installed", 1)
        put("excluded_by_default", 0)
        put("category_id", categoryId)
        put("first_seen_ms", 0)
    }

    private fun session(pkg: String, start: Long) = ContentValues().apply {
        put("package_name", pkg)
        put("start_ms", start)
        put("end_ms", start + 500)
        put("day_epoch", DAY.toEpochDay())
    }

    private fun piece(pkg: String, start: Long, end: Long, day: Long) = ContentValues().apply {
        put("package_name", pkg)
        put("start_ms", start)
        put("end_ms", end)
        put("day_epoch", day)
    }

    private fun rule(id: Long, targetType: String, targetValue: String?, type: String, minutes: Int) =
        ContentValues().apply {
            put("id", id)
            put("target_type", targetType)
            put("target_value", targetValue)
            put("type", type)
            put("minutes_per_day", minutes)
            put("active_days_mask", 0b1111111)
            put("enabled", 1)
        }

    private companion object {
        const val DB_NAME = "migration-test.db"
        val V7_TABLES = listOf(
            "health_records",
            "health_record_values",
            "sleep_sessions",
            "sleep_stages",
            "exercise_segments",
            "exercise_laps",
            "exercise_route_points",
        )
        val SCHEMAS = File("schemas/com.vkoukoutsas.taskmonium.core.database.TaskmoniumDatabase")
        val DAY: LocalDate = LocalDate.of(2026, 11, 30)
        const val MIN_MS = 60_000L
        const val DAY_MS = 86_400_000L
        const val HOUR_MS = 3_600_000L
        val UUID_REGEX = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    }
}
