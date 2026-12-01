# Project guide: decisions, and what each file is for

Written for someone fluent in build systems, CI/CD and infrastructure, but newer to Android. It follows the same
structure as *tastymonium*, so what you learn in one applies to the other. The **new** ingredient here is reading data
from the **OS itself** (usage statistics) instead of from a backend.

---

## 1. Android in 10 bullet points (for a DevOps engineer)

1. **The artifact.** You ship an **AAB** to Google Play, and Play generates device-specific **APKs** from it. For your
   own Pixel 9 you can simply install an APK (`./gradlew installDebug`).
2. **The build** is Gradle + the **Android Gradle Plugin (AGP)**. Every module is a Gradle subproject.
3. **Identity.** `applicationId` (`com.vkoukoutsas.taskmonium`) is the app's permanent identity. Debug builds add
   `.debug`, so both can be installed side by side.
4. **SDK levels.** `compileSdk` = which API you compile against, `targetSdk` = which platform behaviour you opt into
   (both **37 = Android 17** here), `minSdk` = the oldest Android that may install the app (**31 = Android 12**).
   See ADR-0011.
5. **The manifest** declares components and permissions. Module manifests are **merged**: `PACKAGE_USAGE_STATS` and
   `<queries>` come from `core/usagestats`.
6. **Special permissions** (Usage access, Display over other apps, Exact alarms...) are not runtime dialogs: the user
   flips a switch in Settings, and the app re-checks on resume. Usage access is the one this app is built around.
7. **Process lifecycle.** The OS kills your process whenever it likes. UI state lives in ViewModels or
   SavedStateHandle, and data in Room.
8. **Main thread** = UI thread. All I/O runs on background coroutines.
9. **Background work** goes through **WorkManager**: a durable job queue that survives reboots and respects battery.
   We use it to copy the OS usage log into Room every hour.
10. **R8** shrinks and obfuscates release builds, so **always test release builds**.

## 2. Usage tracking in 6 bullet points

1. Android records, for every app, when its screens come to the front and go to the back (a system-wide event log).
2. Any app may read it **if the user grants "Usage access"** (`UsageStatsManager`).
3. The log is **raw**: we have to turn events into sessions ourselves (`UsageSessionizer`). That's like turning
   access logs into user sessions.
4. The OS keeps it only for **a few days**, so we copy it into our own SQLite database (`UsageIngestor`). Think
   log shipping with a retention gap: ship often, idempotently.
5. Third-party apps get **no callbacks** for limits (only Digital Wellbeing, a system app, does). Limits are built
   from periodic checks and notifications (ADR-0009).
6. All the options and their trade-offs: [USAGE_TRACKING.md](USAGE_TRACKING.md).

---

## 3. Key decisions (summary)

Formal records with the trade-offs considered are in [adr/](adr/).

| # | Decision | Why (short) |
|---|----------|-------------|
| 1 | **Kotlin + Jetpack Compose**, no XML layouts | Modern, declarative, previews, testable. [ADR-0002](adr/0002-jetpack-compose-ui.md) |
| 2 | **Multi-module** (`app` / `core:*` / `feature:*`) | Convention plugins define module boundaries. INFRA-05 adds automatic enforcement. [ADR-0003](adr/0003-modularization.md) |
| 3 | **Local-only**: Room is the source of truth, no backend, no INTERNET permission | Privacy, simplicity, history outlives the OS log. [ADR-0004](adr/0004-local-only-room.md) |
| 4 | **Hilt** for DI | Official, compile-time checked, works with ViewModel/WorkManager. [ADR-0005](adr/0005-hilt-di.md) |
| 5 | **UsageStatsManager raw events** as the source | Only public, precise, policy-safe source. [ADR-0007](adr/0007-usage-data-source.md) |
| 6 | **Own sessionizer + whole-day idempotent re-ingestion** | Correct across midnight, retries, races; testable. [ADR-0008](adr/0008-sessionization-and-ingestion.md) |
| 7 | **Limits via notifications first, enforcement later** | No system API for limits; least invasive first. [ADR-0009](adr/0009-limit-enforcement.md) |
| 8 | **Target/compile SDK 37, minSdk 31, Pixel 9 reference device** | Latest platform; managed Pixel 9 emulator in the build. [ADR-0011](adr/0011-sdk-levels-and-reference-device.md) |
| 9 | **MVVM + UDF** (`UiState` down, `Event` up, `Effect`s) | Predictable, testable state. |
| 10 | **Single Activity + type-safe Navigation Compose** | Modern standard; routes are Kotlin classes. |
| 11 | **Convention plugins (`build-logic/`) + version catalog** | DRY build config (like shared CI templates). |
| 12 | **GitHub Actions + Fastlane**, Play internal track optional | Same pipeline as tastymonium. [ADR-0006](adr/0006-cicd-github-actions-fastlane.md), [ADR-0010](adr/0010-distribution.md) |
| 13 | **Charts drawn with Compose Canvas** | A 7-day bar chart doesn't justify a charting library. |
| 14 | **Fakes over mocks** | `core:testing` fakes; tests assert behaviour. |
| 15 | **`TODO("ID")` markers** link stubs to backlog IDs | `git grep "GOAL-0"` shows what a story touches. |
| 18 | **Do not track** (planned): Keep daily totals in Other, or Erase and exclude | Persistent modes, prospective re-enable and database/WAL verification. [ADR-0014](adr/0014-do-not-track.md) |
| 19 | **Time ranges** (implemented): rolling 24 h / 48 h, last 7 calendar days, calendar day / week / month / year | Date reconciliation and refresh work remain in RANGE-11–14. [features/time-ranges.md](features/time-ranges.md) |
| 17 | **History semantics** (planned): category totals use current categories; goal history uses daily snapshots | Simple now, stable streaks later. [ADR-0013](adr/0013-history-semantics-categories-rules.md) |
| 20 | **Fitness from Health Connect only** (implemented, MF): steps plus walking, hiking and cycling, read only, copied to Room in metric/activity-keyed tables; full history import, then catch-up from the last data day; data kept and backed up; fitness goals share the rule table | One merged, de-duplicated source for phone and watch; still offline. [ADR-0015](adr/0015-health-connect-fitness-source.md), [features/fitness.md](features/fitness.md) |
| 21 | **Custom goals are rules with manual entries** (implemented, MC): `TrackingDomain.CUSTOM`, entries in `goal_entries`, one-off period with Overdue, archive keeps entries, own reminder channel with a "Done"/"+1" action | Reuses tiles, statuses and the planner; no separate habit feature. [ADR-0016](adr/0016-custom-goals-as-rules.md), [features/custom-goals.md](features/custom-goals.md) |
| 16 | **Data portability via an open file format + SAF** (planned, M4): monthly CSV sessions + JSON metadata, mirror folder, import with device ids | Backups, web platform, phone changes, still offline. [ADR-0012](adr/0012-data-portability.md), [EXPORT_FORMAT.md](EXPORT_FORMAT.md) |

### Deliberately deferred (and where it plugs in)

| Later need | Where it plugs in, without redesign |
|------------|-------------------------------------|
| Categories UI | `feature:categories`; table, FK, repository and grouping use case already exist |
| Goals & limits UI | `feature:goals`; `usage_rules` table, repository and evaluation already exist |
| Limit notifications | new worker in `core:work` using `EvaluateUsageRulesUseCase` |
| Blocking overlay | foreground service + overlay activity in a new `feature:enforcement` (ADR-0009) |
| Older history | TRK-07 backfill from aggregated buckets in `core:usagestats` |
| Widget | `feature:widget` (Glance) reading `UsageRepository` |
| Backup, web platform, import on another phone | M4 DATA epic: `core:portability` + `feature:portability`, export format v1 ([features/portability.md](features/portability.md)) |
| Automatic multi-device sync | a `core:backend` like tastymonium's, behind interfaces (Phase 2 SYNC, only if file-based import isn't enough) |

---

## 4. Directory & file map

### Root
| Path | What it is |
|------|------------|
| `settings.gradle.kts` | Declares all modules + repositories. Add new modules here. |
| `build.gradle.kts` | Root build; only declares plugin versions (`apply false`). |
| `gradle.properties` | Build-wide flags (parallel, caching, configuration cache). |
| `gradle/libs.versions.toml` | **Version catalog** incl. `compileSdk`/`targetSdk`/`minSdk`. Dependabot updates it. |
| `gradle/wrapper/` | Pins Gradle 9.7.1 (with checksum). |
| `keystore.properties.example` | Template for local release signing (real file gitignored). |
| `Gemfile`, `fastlane/` | Play upload automation + store listing text. |
| `config/detekt/detekt.yml` | Kotlin static analysis rules (INFRA-03). |
| `.github/` | CI, release, promote, instrumented-tests (Pixel 9 managed device), Dependabot, templates. |

### `build-logic/convention/`: our Gradle plugins
| Plugin id | Applied by | Does |
|-----------|-----------|------|
| `taskmonium.android.application` | `app` | AGP app plugin, SDK levels, Java 17, lint |
| `taskmonium.android.application.compose` | `app` | Compose + BOM |
| `taskmonium.android.library` | every Android `core:*` | AGP library + common test deps + Gradle 9 test settings |
| `taskmonium.android.library.compose` | `core:designsystem`, `core:ui` | Compose for libraries |
| `taskmonium.android.feature` | every `feature:*` | library + compose + hilt + nav + the **allowed** core deps |
| `taskmonium.android.room` | `core:database` | Room + KSP + schema export dir |
| `taskmonium.hilt` | modules with DI | Hilt + KSP |
| `taskmonium.jvm.library` | `core:model` | pure Kotlin/JVM |

### `app/`
| Path | What it is |
|------|------------|
| `TaskmoniumApplication.kt` | `@HiltAndroidApp`; WorkManager config with HiltWorkerFactory; schedules hourly ingestion |
| `MainActivity.kt` + `MainActivityViewModel.kt` | Single activity; splash kept until we know: onboarding or Today; theme |
| `navigation/AppNavHost.kt` | The navigation graph; wires features together via lambdas |
| `navigation/TopLevelDestination.kt` | The 4 tabs |
| `ui/TaskmoniumApp.kt` | Adaptive scaffold (bottom bar / rail) |
| `build.gradle.kts` | Versioning, signing, **`pixel9Api37` managed device** |

### `core/`
| Module | Contents |
|--------|----------|
| `model` | `TrackedApp`, `UsageSession`, `AppUsage`, `DailyUsage`, `DayTotal`, `Category`, `UsageRule`, `RuleProgress`, `UserPreferences` |
| `common` | Dispatchers, `ApplicationScope`, `TimeSource` |
| `usagestats` | `UsageEventsDataSource` (queryEvents → `RawUsageEvent`), `UsageAccessChecker` (AppOps), `InstalledAppsDataSource` (labels, categories, launchers); manifest with the permission + `<queries>` |
| `database` | Room: `usage_sessions`, `apps`, `categories`, `usage_rules`; aggregate queries; schema JSON |
| `datastore` | User preferences; ingestion checkpoint |
| `data` | `UsageSessionizer`, `UsageIngestor`, repositories (`Usage`, `App`, `Category`, `UsageRule`, `UserData`), mappers |
| `work` | `UsageIngestionWorker`, `WorkInitializer` |
| `domain` | `EvaluateUsageRulesUseCase`, `GetCategoryUsageUseCase`, `GetPeriodUsageUseCase` |
| `designsystem` | Theme, `UsageColors`, `EmptyState`, `BarChart` |
| `ui` | `AppIcon`, `AppUsageRow`, duration/time formatting |
| `testing` | `MainDispatcherRule`, `HiltTestRunner`, fakes (`TestUsageRepository`...), `TestData` |

### `feature/`
| Module | Status |
|--------|--------|
| `onboarding` | ✅ explain + grant Usage access |
| `today` | ✅ range dashboard, hourly Day and separate daily 7d chart; reconciliation and freshness planned |
| `appdetail` | ✅ per-app ranges, session/bucket rows and Hide |
| `settings` | ✅ access and freshness, appearance and week policy; hidden-app recovery planned |
| `categories` | ✅ inside the Screen time tab ("Apps | Categories") |
| `goals` | ✅ Screen time and Fitness tabs, rule editor for both |
| `portability` | 📋 planned (M4): Data & backup screen. With `core:portability` (format writer/reader) |

Each feature: `XxxScreen.kt` (stateful wrapper + stateless `XxxContent` + previews), `XxxUiState.kt`,
`XxxViewModel.kt`, `navigation/XxxNavigation.kt` (route + `xxxScreen()` + `navigateToXxx()`), tests in `src/test`.

### `docs/`
[USAGE_TRACKING](USAGE_TRACKING.md) · [EXPORT_FORMAT](EXPORT_FORMAT.md) · [ARCHITECTURE](ARCHITECTURE.md) · [PLAN](PLAN.md) · [BACKLOG](BACKLOG.md) ·
[DESIGN](DESIGN.md) · [CICD](CICD.md) · [TESTING](TESTING.md) · [adr/](adr/) · [features/](features/)

---

## 5. How to add a feature module (recipe)

1. Copy `feature/settings` → `feature/<name>`; rename the package and `namespace`.
2. `include(":feature:<name>")` in `settings.gradle.kts`; `implementation(projects.feature.<name>)` in `app`.
3. Register `xxxScreen(...)` in `AppNavHost`; if it's a tab, add a `TopLevelDestination` entry + string.
4. Spec in `docs/features/<name>.md` (from `_TEMPLATE.md`), backlog IDs in `BACKLOG.md`.
