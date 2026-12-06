package com.vkoukoutsas.taskmonium.core.database.migration

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.vkoukoutsas.taskmonium.core.database.dao.CONTINUES_A_PIECE
import java.util.UUID

/**
 * 1 -> 2 (GOAL-11 / CAT-07): `usage_rules` gets typed targets, a foreign key to `categories`, a stable `uid` and a
 * `target_label`. SQLite can't add a foreign key to an existing table, so the table is rebuilt and every row copied:
 *  - APP rules keep their package in `target_package`;
 *  - CATEGORY rules keep their id in `target_category_id` when that category exists. Otherwise (deleted category,
 *    unreadable id) the rule becomes a disabled draft with no target, as CAT-07 would have left it;
 *  - an APP rule without a package is disabled too, so no enabled rule lacks a target;
 *  - every rule gets a random UUID as `uid`.
 * Sessions, apps and categories are untouched. Verified by MigrationTest (JVM, Robolectric) and, after the TRK-09
 * freeze, by the instrumented suite (INFRA-14).
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `usage_rules_new` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uid` TEXT NOT NULL, `target_type` TEXT NOT NULL,
                `target_package` TEXT, `target_category_id` INTEGER, `target_label` TEXT, `type` TEXT NOT NULL,
                `minutes_per_day` INTEGER NOT NULL, `active_days_mask` INTEGER NOT NULL, `enabled` INTEGER NOT NULL,
                FOREIGN KEY(`target_category_id`) REFERENCES `categories`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            INSERT INTO `usage_rules_new` (`id`, `uid`, `target_type`, `target_package`, `target_category_id`,
                `target_label`, `type`, `minutes_per_day`, `active_days_mask`, `enabled`)
            SELECT r.`id`, 'legacy-' || r.`id`, r.`target_type`,
                CASE WHEN r.`target_type` = 'APP' THEN r.`target_value` END,
                c.`id`,
                NULL, r.`type`, r.`minutes_per_day`, r.`active_days_mask`,
                CASE
                    WHEN r.`target_type` = 'CATEGORY' AND c.`id` IS NULL THEN 0
                    WHEN r.`target_type` = 'APP' AND r.`target_value` IS NULL THEN 0
                    ELSE r.`enabled`
                END
            FROM `usage_rules` r
            LEFT JOIN `categories` c ON r.`target_type` = 'CATEGORY' AND CAST(c.`id` AS TEXT) = r.`target_value`
            """.trimIndent(),
        )
        db.execSQL("DROP TABLE `usage_rules`")
        db.execSQL("ALTER TABLE `usage_rules_new` RENAME TO `usage_rules`")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_usage_rules_target_category_id` ON `usage_rules` (`target_category_id`)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_usage_rules_target_package` ON `usage_rules` (`target_package`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_usage_rules_uid` ON `usage_rules` (`uid`)")

        val ids = buildList {
            db.query("SELECT `id` FROM `usage_rules`").use { cursor ->
                while (cursor.moveToNext()) add(cursor.getLong(0))
            }
        }
        ids.forEach { id ->
            db.execSQL(
                "UPDATE `usage_rules` SET `uid` = ? WHERE `id` = ?",
                arrayOf<Any>(UUID.randomUUID().toString(), id),
            )
        }
    }
}

/**
 * 2 -> 3: rules get a period (GOAL periods): `period_type` (DAY | WEEK | MONTH | CUSTOM, existing rules DAY) and the
 * custom dates `period_start` / `period_end`. Columns are only added; nothing else changes.
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `usage_rules` ADD COLUMN `period_type` TEXT NOT NULL DEFAULT 'DAY'")
        db.execSQL("ALTER TABLE `usage_rules` ADD COLUMN `period_start` INTEGER")
        db.execSQL("ALTER TABLE `usage_rules` ADD COLUMN `period_end` INTEGER")
    }
}

/**
 * 3 -> 4 (FIT-03): fitness from Health Connect. Three new tables in a long layout (a metric or activity is a text key,
 * so more data later needs no migration) and two rule columns: `metric` (every existing rule is SCREEN_TIME) and
 * `target_activity`. Only additions: sessions, apps, categories and rules keep every row and value.
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `usage_rules` ADD COLUMN `metric` TEXT NOT NULL DEFAULT 'SCREEN_TIME'")
        db.execSQL("ALTER TABLE `usage_rules` ADD COLUMN `target_activity` TEXT")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `fitness_hourly` (`metric` TEXT NOT NULL, `start_ms` INTEGER NOT NULL,
                `value` REAL NOT NULL, `synced_at_ms` INTEGER NOT NULL, PRIMARY KEY(`metric`, `start_ms`))
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `activity_sessions` (`hc_id` TEXT NOT NULL, `start_ms` INTEGER NOT NULL,
                `end_ms` INTEGER NOT NULL, `zone_offset_s` INTEGER, `hc_type` INTEGER NOT NULL, `activity` TEXT NOT NULL,
                `title` TEXT, `source_package` TEXT NOT NULL, `recording_method` INTEGER, `active_ms` INTEGER NOT NULL,
                `last_modified_ms` INTEGER NOT NULL, `synced_at_ms` INTEGER NOT NULL, PRIMARY KEY(`hc_id`))
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_activity_sessions_start_ms` ON `activity_sessions` (`start_ms`)",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `activity_session_values` (`session_id` TEXT NOT NULL, `metric` TEXT NOT NULL,
                `value` REAL NOT NULL, PRIMARY KEY(`session_id`, `metric`),
                FOREIGN KEY(`session_id`) REFERENCES `activity_sessions`(`hc_id`) ON UPDATE NO ACTION ON DELETE CASCADE)
            """.trimIndent(),
        )
    }
}

/**
 * 4 -> 5 (CUS-02): custom goals. Rule columns for the kind, unit, step and icon of a custom goal, a reminder time and
 * the archive time (all NULL or 1 for existing rules), and the new table `goal_entries`. Only additions.
 */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `usage_rules` ADD COLUMN `custom_kind` TEXT")
        db.execSQL("ALTER TABLE `usage_rules` ADD COLUMN `custom_unit` TEXT")
        db.execSQL("ALTER TABLE `usage_rules` ADD COLUMN `custom_step` INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE `usage_rules` ADD COLUMN `icon` TEXT")
        db.execSQL("ALTER TABLE `usage_rules` ADD COLUMN `reminder_minute` INTEGER")
        db.execSQL("ALTER TABLE `usage_rules` ADD COLUMN `archived_at` INTEGER")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `goal_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `uid` TEXT NOT NULL, `rule_uid` TEXT NOT NULL, `day` INTEGER NOT NULL, `logged_at` INTEGER NOT NULL,
                `amount` INTEGER NOT NULL, `note` TEXT)
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_goal_entries_rule_uid_day` ON `goal_entries` (`rule_uid`, `day`)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_goal_entries_uid` ON `goal_entries` (`uid`)")
    }
}

/**
 * 5 -> 6 (ARCH-03 C): `usage_sessions.is_start`, whether a session is a new "open". Computed once for every stored
 * row with the same rule the range queries used per row until now ([CONTINUES_A_PIECE]), so opens counts don't
 * change. Only an added column and its values: every session keeps its times and day. One pass over the table (a
 * few seconds at most for years of history); the copy before the upgrade (D-2) is kept as usual.
 */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `usage_sessions` ADD COLUMN `is_start` INTEGER NOT NULL DEFAULT 1")
        db.execSQL("UPDATE `usage_sessions` SET `is_start` = 0 WHERE $CONTINUES_A_PIECE")
    }
}

/** Every manual migration, oldest first. */
val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
