# Room schema exports

Room writes one JSON file per database version here
(`com.vkoukoutsas.taskmonium.core.database.TaskmoniumDatabase/<version>.json`) at compile time. **Commit them.** They are:

- the reviewable history of the DB schema (like Flyway/Alembic migration files),
- the input for `MigrationTestHelper` tests in `src/androidTest`, which verify that upgrading from
  every previous version works on a real SQLite engine.

Rule: any PR that changes an `@Entity` must bump `TaskmoniumDatabase.version`, add a migration
(or an `AutoMigration`), and include the new JSON file (INFRA-14).

Why this matters more than usual: the OS only keeps raw usage events for a few days. Usage history older than
that exists **only** in this database, so a destructive migration would permanently erase it.
