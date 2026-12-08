# Testing strategy

## Pyramid

| Level | Where | Runs on | Tools | What to test |
|-------|-------|---------|-------|--------------|
| **Unit** | `src/test` | JVM | JUnit4, Truth, Turbine, coroutines-test | **Sessionizer**, ingestion policy, use cases, ViewModels (with fakes), formatting, mappers |
| **Integration (JVM)** | `src/test` | JVM + Robolectric | Robolectric, work-testing | Worker, DataStore, ingestor with in-memory Room (TRK-05) |
| **Instrumented** | `src/androidTest` | **Pixel 8 Pro / API 37** (managed device or the real phone) | AndroidX Test, Compose UI test, Hilt testing | DAO aggregate queries + migrations on real SQLite; end-to-end journeys |
| **Manual** | — | the real Pixel 9 | Digital Wellbeing for comparison | Accuracy runbook (below), permission flows, release build smoke test |

## The tests that matter most
1. **`UsageSessionizerTest`**: every rule of [USAGE_TRACKING.md §4](USAGE_TRACKING.md#4-sessionization-from-raw-events-to-time-in-app)
   has a test. **Every wrong number seen on the phone becomes a new test case** built from `adb shell dumpsys usagestats`.
2. **`UsageIngestorPolicyTest`**: which days get recomputed (first run, recent, stale, clock skew).
3. **`UsageSessionDaoTest`** (instrumented): SQL aggregation, exclusion, idempotent replace, user choices preserved.
4. **`EvaluateUsageRulesUseCaseTest`**: limit/goal statuses, thresholds, weekdays.

## Conventions
- **Fakes over mocks.** `core:testing` provides `TestUsageRepository`, `TestAppRepository`, `TestUserDataRepository`.
- **ViewModel tests** use `MainDispatcherRule` + Turbine and target public state only.
- **Time:** never `System.currentTimeMillis()` in logic. Inject `TimeSource` and use fixed zones in tests
  (`Europe/Athens`, `UTC`).
- **UI tests** target the stateless `XxxContent` composable (no DI needed).
- **Test names** use backticks and describe behaviour.
- Placeholder tests are `@Ignore("TODO(ID)")`. Remove `@Ignore` when implementing the story.
- Gradle 9 fails a test task that discovers no tests; the convention plugins set `failOnNoDiscoveredTests = false`
  for modules that have none yet.

## Devices
- **Reference device: Pixel 9, Android 17 (API 37).**
- **Managed emulator** (defined in `app/build.gradle.kts`): `pixel8ProApi37`, ATD image, 4 KB pages like the retail
  phone. The first run downloads the system image:
  ```powershell
  ./gradlew pixel8ProApi37DebugAndroidTest
  ```
- **Interactive emulator** in Android Studio: Device Manager → Create device → **Pixel 9** → system image
  **API 37 "Google Play"** (`system-images;android-37.0;google_apis_playstore;x86_64`). Use it to see Digital
  Wellbeing side by side.
- **Physical device:** run connected tests on a disposable installation or emulator. In the prior connected run Taskmonium was absent afterward and had to be reinstalled. Use the normally installed app for the reference Pixel 9 accuracy run.
- The ignored `AppNavigationTest` scaffold attempts to grant Usage access via app-ops. INFRA-06 must provide controlled grant/deny/revoke and reset test state. Verify that the managed workflow discovers active app **and** database tests.

## Commands
```powershell
./gradlew testDebugUnitTest :core:model:test                 # all JVM tests
./gradlew :core:data:testDebugUnitTest --tests "*Sessionizer*"
./gradlew pixel8ProApi37DebugAndroidTest                       # managed Pixel 8 Pro emulator
./gradlew connectedDebugAndroidTest                           # connected phone / running emulator
./gradlew :core:domain:koverHtmlReportDebug :core:domain:koverVerifyDebug  # coverage report and gate (INFRA-08)
```
Reports: `<module>/build/reports/tests/` (HTML), coverage in `<module>/build/reports/kover/`. CI uploads them as
artifacts and writes the number of skipped JVM tests to the run summary.

### Screenshot tests (INFRA-13)

`core:designsystem` and `core:ui` render components on the JVM with Roborazzi (Robolectric native graphics, SDK 36,
360 × 640 dp), light and dark brand theme. Goldens live in `src/test/screenshots/`. A plain `testDebugUnitTest`
only renders them; after an intended visual change run `./gradlew recordRoborazziDebug` and commit the new PNGs;
CI runs `verifyRoborazziDebug`, which fails when more than 1 % of a screenshot's pixels change.

### Coverage gate (INFRA-08)

Kover runs on the JVM tests of `core:model`, `core:data` (ingestion, repositories, import/export) and `core:domain`
(use cases). Hilt factories, `@Module` classes and Room `_Impl` classes are left out. Baseline on 2026-12-07, line
coverage: `core:model` 52.4 %, `core:data` 57.8 %, `core:domain` 87.6 %. The gate (`koverVerify`) sits just under
it: 50 / 55 / 85 %. On 2026-12-08 `core:data` rose to 81.5 % (Room-backed repository tests on Robolectric) and its gate to 80 %. Raise a gate when coverage grows; never lower one. `core:model` is mostly exercised from `core:domain`
tests, which a per-module report does not count.

## Recorded baseline

At `37ba291`: Spotless, Detekt, lint, debug and R8 release builds passed. JVM tests: 91 passed, 2 Settings stubs skipped. Connected Pixel 8 Pro, API 37: 7 database tests passed, navigation and migration stubs skipped. This evidence is separate from the Pixel 9 runbook and hosted CI. See [implementation review](IMPLEMENTATION_REVIEW.md).

Bundled pass 2026-11-30 (SET-03a, TRK-13/14, RANGE-11/12/13, SET-02/04; no device connected): `spotlessApply detekt` clean, `testDebugUnitTest :core:model:test` **137 passed, 0 skipped**, `assembleDebug lintDebug` passed (3 pre-existing lint warnings: ObsoleteSdkInt, QueryPermissionsNeeded ×2), androidTest sources of `core:database`, `app` and `core:testing` compile. Not run (TRK-09 instrumentation freeze until 2026-12-07): `UsageSessionDaoTest` incl. the new `replaceFrom`, opens and empty-window cases. Release (R8) build not re-run.

Categories and goals pass 2026-11-30 (CAT-01/02/03/05/06/07, DET-03/04/05, GOAL-01/02/04/05/09/11, schema v2; no device connected): `spotlessCheck detekt` clean, `testDebugUnitTest :core:model:test` **187 passed, 0 skipped**, `assembleDebug lintDebug` passed. New: Room runs on the JVM under Robolectric (`core:database` `src/test`): `MigrationJvmTest` migrates populated v1 files built from `1.json` and lets Room validate v2 (fails when an index is removed from the migration), `CategoryDaoTest` (seeding SQL, bulk assignment, CAT-07 both paths, FK). Not run (freeze): device `MigrationTest`, `UsageSessionDaoTest`. On-device v1 → v2 upgrade not yet observed.

Periods and notifications pass 2026-11-30 (GOAL-12, GOAL-06/08, schema v3; no device): `spotlessCheck detekt` clean, `testDebugUnitTest :core:model:test` **208 passed, 0 skipped**, `assembleDebug lintDebug` passed. `MigrationJvmTest` covers 1→3 and 2→3. Pending on device: v2→v3 upgrade, notification permission prompt, actual posting and timing of the 15-minute check under Doze.

Fitness pass 2026-11-30 (FIT-01..14, schema v4, Health Connect client 1.1.0; no device): `spotlessApply detekt` clean, `testDebugUnitTest :core:model:test` **245 passed, 0 skipped**, `assembleDebug lintDebug` passed (no new lint warnings). New JVM coverage: `MigrationJvmTest` 3→4 and 1→4 with populated rules, `FitnessDaoTest` (Room on Robolectric: upsert by hour, half-open ranges, session values kept on update), `HealthConnectSyncTest` (11: catch-up window from the newest data's day but never later than yesterday, late uploads, nothing deleted, failures write nothing, import newest first to the oldest record, resume at the saved cursor after a rate limit, fallback stop after 12 empty chunks, per-item import when exercise is granted later), `FitnessRulesTest` (steps/minutes/sessions over day and week, overlapping recordings once, no-data vs zero, reminder and "Goal reached" texts), per-area gating in `CheckRuleNotificationsUseCaseTest`, Fitness / Goals-split / fitness-editor / onboarding / settings view models. Not covered on the JVM: the Health Connect adapter itself (`connect-testing` pins an alpha client, so the sync is tested against a fake `HealthDataSource`). Device `MigrationTest` extended to 1→4, not run (freeze). **Pending on the Pixel 8 Pro (FIT-15):** v3→v4 upgrade with the real database (back it up first), the Health Connect permission dialog (needs the rationale activity), history and background features present, full-history import time and resume, catch-up after a late watch upload, a week of steps and walks/rides against the Fit and watch apps, fitness reminder and "Goal reached" delivery, notification tap opening the right Goals tab.

JVM baseline repair 2026-12-07 (execution plan step 1; no device): HEAD did not compile or pass as a whole, because per-feature commits were only checked module by module. Fixed: a duplicate string, a deprecated `createComposeRule`, a missing Room dependency in `core:data`, about 40 Detekt findings (suppressed with a reason, project convention), a ktlint file name, and about 30 stale tests that no longer matched main code (date-dependent `HealthConnectSyncTest` cases around the October DST change and the HCD-13 30-day re-read, coroutine debug thread names and stack-trace-recovered exceptions, a rule without a name, a predictor test that ignored the 5 s the stored session ends before now). Result: `spotlessApply detekt testDebugUnitTest :core:model:test :core:portability:test assembleDebug spotlessCheck` clean, **909 tests, 0 failed, 2 skipped**. The 2 skipped are `DatabaseFilesTest` "copyBeforeUpgrade copies older db, folds wal" and `DatabaseMaintenanceTest` "vacuumInto binds path": Robolectric's native SQLite fails with SQLITE_CANTOPEN on WAL-mode files on Windows, so they are skipped there (`assumeWalFilesOpenable`) and must run on the Linux CI. Still pending (freeze): all instrumented tests.

I18N-01 notifications pass 2026-12-08 (execution plan step 2; no device): `spotlessApply detekt testDebugUnitTest :core:model:test :core:portability:test assembleDebug :app:lintDebug spotlessCheck` pass; **934 JVM tests, 0 failed, 2 skipped** (the Windows-only WAL checks). New: `AllModulesStringParityTest` (EN/EL keys, plural quantities and arguments in every module), the `Msg` parity tests in `ResourceTextsTest`, `AchievementTextsTest`, a Greek channel test in `RuleNotifierTest`. Lint `MissingTranslation` is now an error; it also surfaced a `% a` format error in `goals_alert_close_summary` (now `formatted="false"`). Pending on the device (step 6): one notification of each kind in Greek and the channel names under Settings > Notifications.

SYNC-01 pass 2026-12-08 (execution plan step 2b; no device): same command set passes; **943 JVM tests, 0 failed, 2 skipped** (the Windows-only WAL checks). New: `RefreshCoordinatorTest` (2-min / 30-min throttles, forced reads, failures retried, no access), `SyncScheduleTest` (6-hour periods, Health Connect idle-only), `HealthConnectSyncTest` (a trusted token with no changes reads nothing; the daily re-read from 06:00), `CheckRuleNotificationsUseCaseTest` (hourly Health Connect reads for the goal check). Pending on the device (step 6): see the SYNC-01 checks in PLAN step 2b.
Pre-install pass 2026-12-08 (steps 2 and 3 done; step 4 SET-05 not started, by the owner's decision): `spotlessApply detekt testDebugUnitTest :core:model:test :core:portability:test` plus Kover gates, `assembleDebug`, `:app:lintDebug` and `spotlessCheck` pass; **968 JVM tests, 0 failed, 2 skipped** (the Windows-only WAL checks). New: GOAL-08/20/18, RANGE-10, CAT-02 tests; INFRA-14 restored-v1 ingestion in `MigrationJvmTest`; INFRA-08 Room-backed repository, fitness and diagnostics tests (`core:data` 81.5 %). Instrumented tests (`connectedDebugAndroidTest`, `MigrationTest`) not run.

Release manifest & declarations pass 2026-12-08 (REL-05 / SET-03a): `:app:assembleRelease` (R8 + resource shrinking + `lintVitalRelease`) and `:app:verifyReleasePermissions` (`Permissions OK: 11 requested, all allowed.`) passed; merged release manifest audited against `permissions-allowlist.txt`, `PLAY_DECLARATIONS.md`, `site/privacy.html`, `backup_rules.xml`, `data_extraction_rules.xml`, and `core/healthconnect/src/main/AndroidManifest.xml` (no `INTERNET`, debug-only HC types excluded, 6-hour sync cadence and `Delete all data` copy aligned).

## Accuracy runbook (TRK-09, before 1.0 and after sessionizer changes)

1. Install on the reference Pixel 9, grant access and compare for seven days.
2. Record Taskmonium and Digital Wellbeing totals and top five, with app version, zone, access state, exclusions and last refresh. Use the same period and document any known difference in accounting.
3. Investigate material unexplained gaps (about 5% as a starting signal). Reduce relevant events to anonymized/synthetic fixtures. Keep the device's raw usage history private.
4. Exercise midnight, time-zone travel, quick lock/unlock, app switch, split screen, PiP, timeout, restart and access revocation and return. Record differences for overlapped intervals and system surfaces.

## Regression work to schedule

| Work | Evidence |
|---|---|
| TRK-13/14 and DATA-03 | Typed permission and stale states; initial failure/retry; worker/UI ordering; interrupted writes; restore populated v1 with absent checkpoint, short nonempty OS log, and two refreshes. Record cloud backup and device transfer separately. |
| RANGE-11/12/13 | DST, cross-zone midnight/month, zero-width interval, history gaps, unequal comparison windows and open counts. Reconcile header, chart, list and detail; cover resume and midnight with a fake clock. |
| INFRA-06 and SET-02/04 | Real navigation from cold start through permission, tab/range selection, App Detail, hide/undo and revocation. Enable Settings tests with a version fake. Cover theme, week policy and last refresh. |
| INFRA-14 and DATA-06/08/09a/18 | Populated fixture for every supported old schema, stable identity, mixed sources, partial overlap, import retry and unchanged data on failure. For recovery tests use a disposable install and verified export. |
| DNT-01–10 and GOAL-09/10/11 | DNT conversion/import races, post-cutoff protection and database/WAL verification. Overlapping rules and thresholds, disable/delete integrity, missing usage and late evaluation without rewriting history. |
| A11Y-01, RANGE-14 and REL-08 | TalkBack, 200% font scale, meaningful chart summaries and touch targets; year-view query measurement; signed installation/recovery smoke test. |

## Definition of Done

- Record code/spec completion, automated evidence, reference-device evidence and hosted confirmation separately where applicable. Link results, list skips and keep unresolved acceptance criteria open.
- Cover each changed contract with the smallest meaningful test and verify failure/retry for data-changing operations.
- New UI covers its relevant loading, empty, partial and error states plus light/dark and accessibility. Run the checks appropriate to the changed workflow.
- Schema work includes committed schema JSON and a populated migration test. Access/distribution changes include merged-manifest evidence before release.
