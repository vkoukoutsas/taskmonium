# Taskmonium

Local-first Android usage tracker. Kotlin, Compose, Hilt, Room, DataStore, WorkManager.
Use the checked-in Gradle wrapper. On Windows, use `.\gradlew.bat`.

## Architecture rules

- Keep feature modules independent. Access data through repositories or use cases.
- Keep Android usage APIs behind `core:usagestats` adapters.
- Preserve usage history. Provide a migration for every Room schema change and
  verify it with an instrumented test. Never use destructive migration.
- Keep usage processing on-device. Treat network, account, and sync changes as
  explicit product decisions.

## Verification

- Run the smallest Gradle test task relevant to the change.
- Before committing Kotlin/Gradle changes: `.\gradlew.bat spotlessApply detekt` (CI runs `spotlessCheck detekt`).
- JVM suite: `.\gradlew.bat testDebugUnitTest :core:model:test :core:portability:test`
- Connected Android tests: `.\gradlew.bat connectedDebugAndroidTest`
- **Temporary freeze (TRK-09):** run no instrumentation (`connectedDebugAndroidTest`, managed-device or any
  `androidTest` task) until TRK-09 is complete **and** not before 2026-12-07. The accuracy run uses the owner's
  daily Pixel 8 Pro, and an earlier connected run uninstalled the app there. Write JVM tests now and record
  instrumented checks as pending. The owner lifts this rule after 2026-12-07.
- Report what ran and what still needs verification. Check for skipped tests.

## Open only when relevant

- Module boundaries and runtime flows → `docs/ARCHITECTURE.md`
- Ingestion windows and session semantics → `docs/USAGE_TRACKING.md`
- Pixel 9 verification → `docs/TESTING.md`
- Import, export, and backup format → `docs/EXPORT_FORMAT.md`
- Signing and release workflows → `docs/CICD.md`

## Picking the next item

- Next items to plan or implement come from `docs/BACKLOG.md` and `docs/PLAN.md` only.
- **Skip `docs/BACKLOG-ARCHIVE-IMPLEMENTED.md`.** It holds finished items and is for analysis only (how something was
  built, past decisions). When an item reaches ☑ / ✓, move its row there unchanged.
