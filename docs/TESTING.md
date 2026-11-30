# Testing strategy

## Pyramid

| Level | Where | Runs on | Tools | What to test |
|-------|-------|---------|-------|--------------|
| **Unit** | `src/test` | JVM | JUnit4, Truth, Turbine, coroutines-test | **Sessionizer**, ingestion policy, use cases, ViewModels (with fakes), formatting, mappers |
| **Integration (JVM)** | `src/test` | JVM + Robolectric | Robolectric, work-testing | Worker, DataStore, ingestor with in-memory Room (TRK-05) |
| **Instrumented** | `src/androidTest` | **Pixel 9 / API 37** (managed device or the real phone) | AndroidX Test, Compose UI test, Hilt testing | DAO aggregate queries + migrations on real SQLite; end-to-end journeys |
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
- **Managed emulator** (defined in `app/build.gradle.kts`): `pixel9Api37`, ATD image, 4 KB pages like the retail
  phone. The first run downloads the system image:
  ```powershell
  ./gradlew pixel9Api37DebugAndroidTest
  ```
- **Interactive emulator** in Android Studio: Device Manager → Create device → **Pixel 9** → system image
  **API 37 "Google Play"** (`system-images;android-37.0;google_apis_playstore;x86_64`). Use it to see Digital
  Wellbeing side by side.
- **Real Pixel 9:** `./gradlew connectedDebugAndroidTest` with the phone connected (USB or Wireless debugging).
- Instrumented tests grant Usage access via `appops set <pkg> GET_USAGE_STATS allow` (see `AppNavigationTest`).

## Commands
```powershell
./gradlew testDebugUnitTest :core:model:test                 # all JVM tests
./gradlew :core:data:testDebugUnitTest --tests "*Sessionizer*"
./gradlew pixel9Api37DebugAndroidTest                         # managed Pixel 9 emulator
./gradlew connectedDebugAndroidTest                           # connected phone / running emulator
```
Reports: `<module>/build/reports/tests/` (HTML). CI uploads them as artifacts.

## Accuracy runbook (TRK-09, before 1.0 and after any sessionizer change)
1. Install on the Pixel 9, grant access, use the phone normally for 7 days.
2. Each evening, compare Taskmonium's Today with Settings → Digital Wellbeing → Dashboard: the total and the top 5 apps.
3. Write the numbers down (a table in the PR). Differences above about 5 % on an app → capture
   `adb shell dumpsys usagestats`, reduce it to the relevant events, and add a `UsageSessionizerTest` case.
4. Edge cases to provoke: midnight crossing, video with screen timeout, split screen, PiP, phone restart,
   revoking and re-granting access, airplane mode (should not matter: no network).

## Definition of Done (per backlog item)
- Acceptance criteria covered by at least one automated test (unit preferred).
- New UI has previews (light/dark) and an empty or error state.
- CI green; no new lint errors.
