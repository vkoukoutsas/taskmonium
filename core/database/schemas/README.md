# Room schema exports

Room writes one JSON file per database version here
(`com.vkoukoutsas.taskmonium.core.database.TaskmoniumDatabase/<version>.json`) at compile time. **Commit them.** They are:

- the reviewable history of the DB schema (like Flyway/Alembic migration files),
- the input for the migration tests: `MigrationJvmTest` (`src/test`, Robolectric) builds a populated database from
  an old JSON and opens it with the current Room database, so Room migrates and validates it on every JVM run;
  `MigrationTest` (`src/androidTest`, `MigrationTestHelper`) repeats it on a device's SQLite.

| Version | Change | Migration |
|---------|--------|-----------|
| 1 | usage_sessions, apps, categories, usage_rules | — |
| 2 | usage_rules: typed targets with FK to categories (SET NULL), uid, target_label (GOAL-11 / CAT-07) | `MIGRATION_1_2` (table rebuild) |
| 3 | usage_rules: period_type (DAY/WEEK/MONTH/CUSTOM, default DAY), period_start, period_end (goal periods) | `MIGRATION_2_3` (add columns) |
| 4 | Fitness from Health Connect (FIT-03): fitness_hourly, activity_sessions, activity_session_values (long metric/activity-keyed layout); usage_rules.metric (default SCREEN_TIME), target_activity | `MIGRATION_3_4` (add tables and columns) |

Rule: any PR that changes an `@Entity` must bump `TaskmoniumDatabase.version`, add a migration
(or an `AutoMigration`), and include the new JSON file (INFRA-14).

Why this matters more than usual: the OS only keeps raw usage events for a few days. Usage history older than
that exists **only** in this database, so a destructive migration would permanently erase it.
