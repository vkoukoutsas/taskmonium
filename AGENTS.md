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
- JVM suite: `.\gradlew.bat testDebugUnitTest :core:model:test`
- Connected Android tests: `.\gradlew.bat connectedDebugAndroidTest`
- Report what ran and what still needs verification. Check for skipped tests.

## Open only when relevant

- Module boundaries and runtime flows → `docs/ARCHITECTURE.md`
- Ingestion windows and session semantics → `docs/USAGE_TRACKING.md`
- Pixel 9 verification → `docs/TESTING.md`
- Import, export, and backup format → `docs/EXPORT_FORMAT.md`
- Signing and release workflows → `docs/CICD.md`
