package com.vkoukoutsas.taskmonium.core.database.migration

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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

/** Every manual migration, oldest first. */
val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3)
