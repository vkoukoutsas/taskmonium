package com.vkoukoutsas.taskmonium.core.database

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vkoukoutsas.taskmonium.core.database.migration.MIGRATION_10_11
import com.vkoukoutsas.taskmonium.core.database.migration.MIGRATION_11_12
import com.vkoukoutsas.taskmonium.core.database.migration.MIGRATION_12_13
import com.vkoukoutsas.taskmonium.core.database.migration.MIGRATION_13_14
import com.vkoukoutsas.taskmonium.core.database.migration.MIGRATION_14_15
import com.vkoukoutsas.taskmonium.core.database.migration.MIGRATION_1_2
import com.vkoukoutsas.taskmonium.core.database.migration.MIGRATION_2_3
import com.vkoukoutsas.taskmonium.core.database.migration.MIGRATION_3_4
import com.vkoukoutsas.taskmonium.core.database.migration.MIGRATION_4_5
import com.vkoukoutsas.taskmonium.core.database.migration.MIGRATION_5_6
import com.vkoukoutsas.taskmonium.core.database.migration.MIGRATION_6_7
import com.vkoukoutsas.taskmonium.core.database.migration.MIGRATION_7_8
import com.vkoukoutsas.taskmonium.core.database.migration.MIGRATION_8_9
import com.vkoukoutsas.taskmonium.core.database.migration.MIGRATION_9_10
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Uses MigrationTestHelper + the exported JSON in /schemas to verify every upgrade path on a device.
 * The single most important test for not destroying usage history (which the OS no longer has).
 * The JVM twin (MigrationJvmTest, Robolectric) covers rule targets in detail; this one checks the real SQLite.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), TaskmoniumDatabase::class.java)

    @Test
    fun migrateAll_fromV1_toLatest_keepsSessionsAndRules() {
        helper.createDatabase(DB, 1).use { db ->
            db.insert(
                "usage_sessions",
                SQLiteDatabase.CONFLICT_ABORT,
                ContentValues().apply {
                    put("package_name", "insta")
                    put("start_ms", 0L)
                    put("end_ms", 1_000L)
                    put("day_epoch", 20_000L)
                },
            )
            db.insert(
                "usage_rules",
                SQLiteDatabase.CONFLICT_ABORT,
                ContentValues().apply {
                    put("target_type", "TOTAL")
                    put("type", "LIMIT")
                    put("minutes_per_day", 120)
                    put("active_days_mask", 0b1111111)
                    put("enabled", 1)
                },
            )
            db.insert(
                "categories",
                SQLiteDatabase.CONFLICT_ABORT,
                ContentValues().apply {
                    put("name", "Social")
                    put("color_argb", 0xFF1E88E5)
                    put("sort_order", 0)
                },
            )
        }
        helper.runMigrationsAndValidate(
            DB,
            15,
            true,
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10,
            MIGRATION_10_11,
            MIGRATION_11_12,
            MIGRATION_12_13,
            MIGRATION_13_14,
            MIGRATION_14_15,
        ).use { db ->
            db.query("SELECT COUNT(*) FROM hidden_activity_sessions").use {
                it.moveToFirst()
                assertEquals(0, it.getInt(0)) // v15 (FIT-19): nothing hidden yet
            }
            db.query("SELECT COUNT(*) FROM unlock_events").use {
                it.moveToFirst()
                assertEquals(0, it.getInt(0)) // v14 (TRK-06): unlocks start empty
            }
            db.query(
                "SELECT (SELECT COUNT(*) FROM tracking_policies) + (SELECT COUNT(*) FROM retained_daily_totals)",
            ).use {
                it.moveToFirst()
                assertEquals(0, it.getInt(0)) // v13 (DNT-01): every app is tracked
            }
            db.query("SELECT (SELECT COUNT(*) FROM achievements) + (SELECT COUNT(*) FROM goal_groups)").use {
                it.moveToFirst()
                assertEquals(0, it.getInt(0)) // v12 (ACH-01, ACH-07): nothing earned or grouped yet
            }
            db.query("SELECT repeat_unit IS NULL, created_at_ms IS NULL FROM usage_rules").use {
                it.moveToFirst()
                assertEquals(1, it.getInt(0)) // v11 (GOAL-10): older goals have no repeat count
                assertEquals(1, it.getInt(1))
            }
            db.query("SELECT COUNT(*) FROM rule_results").use {
                it.moveToFirst()
                assertEquals(0, it.getInt(0))
            }
            db.query("SELECT part_only FROM usage_rules").use {
                it.moveToFirst()
                assertEquals(0, it.getInt(0)) // v10 (CMB-01): existing goals are not part-only
            }
            db.query("SELECT COUNT(*) FROM rule_parts").use {
                it.moveToFirst()
                assertEquals(0, it.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM usage_sessions WHERE device_id IS NULL").use {
                it.moveToFirst()
                assertEquals(1, it.getInt(0)) // v9 (DATA-08): every stored session is this phone's
            }
            db.query("SELECT COUNT(*) FROM devices").use {
                it.moveToFirst()
                assertEquals(0, it.getInt(0))
            }
            db.query("SELECT name, length(uid) FROM categories").use {
                it.moveToFirst()
                assertEquals("Social", it.getString(0))
                assertEquals(36, it.getInt(1)) // v8 (DATA-06): every category has a UUID
            }
            db.query("SELECT COUNT(*) FROM health_records").use {
                it.moveToFirst()
                assertEquals(0, it.getInt(0)) // v7 (HCD-01): new tables start empty
            }
            db.query("SELECT is_start FROM usage_sessions").use {
                it.moveToFirst()
                assertEquals(1, it.getInt(0)) // v6 (ARCH-03 C): a lone session is an open
            }
            db.query("SELECT COUNT(*) FROM usage_sessions").use {
                it.moveToFirst()
                assertEquals(1, it.getInt(0))
            }
            db.query("SELECT enabled, metric FROM usage_rules").use {
                it.moveToFirst()
                assertEquals(1, it.getInt(0))
                assertEquals("SCREEN_TIME", it.getString(1)) // v4 (FIT-03): every older rule is screen time
            }
            db.query("SELECT COUNT(*) FROM fitness_hourly").use {
                it.moveToFirst()
                assertEquals(0, it.getInt(0))
            }
            db.query("SELECT custom_step, archived_at IS NULL FROM usage_rules").use {
                it.moveToFirst()
                assertEquals(1, it.getInt(0)) // v5 (CUS-02): custom columns default for older rules
                assertEquals(1, it.getInt(1))
            }
            db.query("SELECT COUNT(*) FROM goal_entries").use {
                it.moveToFirst()
                assertEquals(0, it.getInt(0))
            }
        }
    }

    private companion object {
        const val DB = "migration-test.db"
    }
}
