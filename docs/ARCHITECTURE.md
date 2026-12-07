# Architecture

Based on Google's official [app architecture guide](https://developer.android.com/topic/architecture) and the
module layout of the open-source **Now in Android** app, the same as the sibling project *tastymonium*, minus the
backend. There is **no server**: the "remote" data source is the Android OS itself.

## Layers

```mermaid
flowchart TB
    subgraph UI["UI layer (feature:*)"]
        S[Screen / Content<br/>Composables] -->|events| VM[ViewModel]
        VM -->|StateFlow&lt;UiState&gt;| S
    end
    subgraph Domain["Domain layer (core:domain)"]
        UC[EvaluateUsageRulesUseCase<br/>GetCategoryUsageUseCase]
    end
    subgraph Data["Data layer (core:data)"]
        R[Repositories]
        IN[UsageIngestor<br/>+ UsageSessionizer]
    end
    subgraph Sources["Data sources"]
        DB[(Room DB<br/>core:database)]
        DS[DataStore<br/>core:datastore]
        OS[UsageStatsManager · AppOps · PackageManager<br/>core:usagestats]
    end
    subgraph Sched["Scheduling (core:work)"]
        WM[UsageIngestionWorker<br/>hourly]
    end
    VM --> UC
    VM --> R
    UC --> R
    R --> DB
    R --> DS
    R -->|refresh| IN
    WM -->|refresh| R
    IN --> OS
    IN --> DB
    OS --> AND[(Android OS<br/>usage event log)]
```

- **UI layer:** Composables render `UiState`. User actions become `Event`s sent to the ViewModel, and one-off things
  (navigate after onboarding) are `Effect`s. The ViewModel is the single writer of state (unidirectional data flow).
- **Domain layer:** business rules shared across features, as pure functions with a thin Flow wrapper
  (`EvaluateUsageRulesUseCase.evaluate(...)` is implemented and tested; Goals, Today badges and the limit notifier are planned consumers).
- **Data layer:** repositories are the only entry point to data. **All reads come from Room.** `refresh()` runs the
  ingestor, which turns the OS event log into sessions and replaces whole days in Room. Room emits, and the UI updates.
- **Data sources:** `core:usagestats` wraps every Android API that reads usage, permission state or app metadata
  behind interfaces (`UsageEventsDataSource`, `UsageAccessChecker`, `InstalledAppsDataSource`), so everything above it
  runs in plain JVM tests.
- **Scheduling:** `core:work` decides *when* ingestion runs. `core:data` decides *what* it does.

Why Room and not "just ask the OS each time"? The OS keeps the raw event log **only for a few days**, and querying
and re-sessionizing a week of events on every screen is wasteful. Room is the long-term memory and makes every screen
instant ([USAGE_TRACKING.md §5](USAGE_TRACKING.md#5-ingestion-copying-the-os-log-into-room)).

## Module dependency graph

```mermaid
flowchart LR
    app --> feature_onboarding & feature_today & feature_appdetail & feature_categories & feature_goals & feature_fitness & feature_settings
    app --> core_work
    feature_onboarding & feature_today & feature_appdetail & feature_categories & feature_goals & feature_fitness & feature_settings --> core_domain & core_ui
    core_ui --> core_designsystem & core_model
    core_domain --> core_data
    core_work --> core_data
    core_data --> core_database & core_datastore & core_usagestats & core_healthconnect
    core_database & core_datastore & core_usagestats & core_healthconnect --> core_model
    core_data & core_usagestats & core_datastore --> core_common
```

Rules:
1. Features never depend on other features.
2. Features never depend on data *sources* (`core:database`, `core:usagestats`) directly, only on repositories/use cases.
3. `core:model` depends on nothing; it is pure Kotlin (java.time only).
4. Android framework usage APIs (`UsageStatsManager`, `AppOpsManager`, `PackageManager`) never leave
   `core:usagestats` (implementations are `internal`). Exceptions: UI-only intents (opening Settings) and app icons
   (`core:ui/AppIcon`).
5. Only `app` sees everything; it is the composition root (DI graph + navigation graph).

Rules 1 and 2 are enforced at configuration time by `AndroidFeatureConventionPlugin` (INFRA-05 / ARCH-16): a
`feature:*` production dependency on another feature or on `core:database`, `core:datastore`, `core:usagestats`,
`core:healthconnect` or `core:work` fails the build with a message. Test configurations are not checked.

## Data flow: "Open the app in the evening"

```mermaid
sequenceDiagram
    participant UI as TodayScreen
    participant VM as TodayViewModel
    participant R as UsageRepository
    participant I as UsageIngestor
    participant OS as UsageStatsManager
    participant DB as Room
    UI->>VM: Resumed
    VM->>R: observeAppUsageInRange(today)
    R->>DB: clipped SUM/COUNT GROUP BY package (Flow)
    DB-->>VM: rows from the last ingestion (instant)
    VM->>R: refresh()
    R->>I: ingest()
    I->>OS: queryEvents(startOf(lastRunDay), now)
    OS-->>I: RESUMED/PAUSED/SCREEN_* events
    I->>I: sessionize (merge, split at midnight)
    I->>DB: replace days >= lastRunDay (1 transaction)
    DB-->>VM: Flow re-emits, totals update
```

## Planned (M4): data portability

Spec: [features/portability.md](features/portability.md) · format: [EXPORT_FORMAT.md](EXPORT_FORMAT.md) · ADR-0012.

```mermaid
flowchart LR
    DB[(Room<br/>usage_sessions + device_id)] --> PR[PortabilityRepository<br/>core:data]
    PR --> FMT[core:portability<br/>format v1 writer/reader]
    PR --> SAF[DocumentStorageDataSource<br/>Storage Access Framework]
    SAF --> LOC[User-chosen location<br/>local folder · SD · Drive · cloud provider]
    LOC -.sync app / provider.-> CLOUD[(Cloud)]
    LOC --> WEB[Web platform / DuckDB / pandas]
    LOC --> OTHER[Another phone: import]
    WM[core:work<br/>MirrorWorker after ingestion<br/>weekly ArchiveBackupWorker] --> PR
```

- New modules: `core:portability` (pure Kotlin format code) and `feature:portability` (Data & backup screen).
  `core:data` gets `PortabilityRepository`.
- **Built so far (2026-12-07):** `core:portability` exists (`ArchiveWriter`, `ArchiveReader`, format v1 types; no
  Android dependency). Export runs through `ExportRepository` → `ArchiveExporter` in `core:data`, reading Room through
  the narrow `ExportSource`; the Export and Import backup rows live in `feature:settings` (Data & backup) for now.
- **Import (DATA-08/09a/16):** `ImportRepository` reads the file with `ArchiveReader`, plans with the pure
  `ImportPlanner` (no Android, JVM-tested) and writes one `ImportDao.apply` transaction under `UsageIngestor.exclusive`,
  so an import and an ingestion never interleave. Rules in EXPORT_FORMAT §6.2.
- **Provenance (DATA-06, schema 9):** `usage_sessions.device_id` is NULL for this phone's sessions (every row from
  before schema 9, and history imported as "this phone") and the export id of another phone otherwise; `devices` holds
  imported phones and this phone's earlier ids (aliases). Ingestion replaces and the views read NULL rows only, and
  `is_start` links pieces of the same device only. `ExportDevice` keeps this installation's id in `noBackupFilesDir`.
- The app still has **no INTERNET permission**. Files go through SAF to wherever the user points it, and any cloud
  upload is done by that provider or sync app.

## Fitness from Health Connect (MF, implemented 2026-11-30)

Spec: [features/fitness.md](features/fitness.md) · ADR-0015.

```mermaid
flowchart LR
    HC[(Health Connect<br/>phone · watch · apps)] --> HCA[core:healthconnect<br/>HealthDataSource · permissions · availability]
    HCA --> SYNC[HealthConnectSync<br/>core:data]
    SYNC --> DB[(Room<br/>fitness_hourly · activity_sessions<br/>activity_session_values)]
    SYNC --> DS[DataStore health_sync<br/>import cursor · floor · imported items]
    WM[core:work<br/>FitnessHistoryImportWorker one-time<br/>FitnessSyncWorker hourly] --> SYNC
    DB --> FR[FitnessRepository] --> UC[GetFitnessSummary · EvaluateFitnessRules<br/>core:domain]
    UC --> FF[feature:fitness] & FG[feature:goals]
    UC --> RC[RuleCheckWorker]
```

- New modules: `core:healthconnect` (adapter, like `core:usagestats`) and `feature:fitness`. `core:data` gets
  `FitnessRepository` and `HealthConnectSync` (`@Singleton` + `Mutex`, the only writer of the fitness tables).
- Rule 4 applies the same way: Health Connect classes never leave `core:healthconnect`. Its permission request
  contract is the UI-only exception, as opening Settings is for usage access.
- Scope v1: steps (aggregate API, never raw sums) and walking, hiking and cycling sessions. Read only. Long tables
  (metric or activity as a text key), so new data needs no migration. Hourly buckets by UTC instant, periods in the
  viewing zone (RANGE-11).
- Sync: a one-time history import back to the oldest record, then a catch-up from the start of the last day with
  data (never later than yesterday) to now. Upsert only; imported data is never deleted.
- The rule check refreshes per domain: usage ingestion for screen-time rules, a Health Connect sync for fitness rules.

### Every Health Connect type (HCD, 2026-12-06)

```mermaid
flowchart LR
    SRC[HealthDataSource<br/>hourly · sessions · sessionValues · records · sleep · changes] --> IMP[CatalogImporter<br/>one per HealthDataType]
    IMP --> STORE[HealthStore<br/>RoomHealthStore]
    STORE --> MAIN[(taskmonium.db<br/>fitness_hourly · activity_sessions + details<br/>sleep_* · health_records*)]
    STORE --> SENS[(health_sensitive.db<br/>sensitive_records*)]
```

- `HealthDataType` (core:model) is the catalog; its `storage` picks the importer path: hourly metrics
  (`HourlyMetrics`, aggregate API only), exercise sessions with segments, laps, route and per-session values, sleep
  with stages, records with values (`health_records` / `health_record_values`), or sensitive records.
- `HealthStore` is the importers' only write interface; cross-table writes are `@Transaction` DAO methods because
  `core:data` has no Room dependency.
- Series data is stored as summaries only (H1): hourly avg/min/max/count and per-record `_avg/_min/_max/sample_count`.
- Cycle tracking and sexual activity (H4) live in `health_sensitive.db` (`SensitiveHealthDatabase`, own schema and
  migrations), excluded from cloud backup, device transfer and backup files; no copy-before-upgrade or damaged-file
  recovery, since Health Connect is the source.
- Deletions (H5): after a clean run, the ids from the Changes API get `deleted_in_hc_ms` in both databases; every read
  hides them; a re-import clears the mark. A deletion of an hourly type re-reads the last 30 days of hours.
- A type is read only when its permission is granted; per-session values only for readable types; a route is replaced
  only when it was readable.
- What is asked for follows the merged manifest (HCD-12, H6): `HealthConnectDataSource` reads the app's requested
  permissions, so `HealthPermissionState.offered` is the declared, supported types and
  `HealthPermissionNames.toRequest` builds the dialog's set. Release declares `core/healthconnect/src/main`'s
  permissions only (checked by `verifyReleasePermissions`); `src/debug/AndroidManifest.xml` adds every other type and
  routes. Moving a type to release = moving its line to `src/main` plus the allowlist and Play declarations (HCD-14).

## Custom goals (MC, implemented 2026-12-01)

Spec: [features/custom-goals.md](features/custom-goals.md) · ADR-0016.

```mermaid
flowchart LR
    UI[feature:goals<br/>Personal tab · log sheet · editor] --> LOG[LogCustomGoalUseCase<br/>core:domain]
    NA[GoalLogReceiver<br/>core:work, not exported] --> LFN[LogFromNotificationUseCase] --> LOG
    LOG --> GER[GoalEntryRepository<br/>core:data] --> DB[(Room v7<br/>goal_entries · usage_rules)]
    DB --> EC[EvaluateCustomGoalsUseCase] --> OBS[ObserveRuleProgressUseCase]
    OBS --> UI & RC[RuleCheckWorker → RuleNotificationPlanner<br/>channel personal_reminders]
```

- Custom goals are `UsageRule`s in `TrackingDomain.CUSTOM`; progress is the sum of `goal_entries` per local day.
- `GoalLogReceiver` handles the notification's "Done"/"+1" action: one log per reminder (token), never unchecks.

## Combined goals (MG, implemented 2026-12-07)

```mermaid
flowchart LR
    ED[feature:goals<br/>Combined tab · CombinedEditor] --> REPO[UsageRuleRepository<br/>upsertCombined] --> DB[(Room v10<br/>usage_rules · rule_parts)]
    DB --> OBS[ObserveRuleProgressUseCase] --> ECB[EvaluateCombinedGoalsUseCase]
    ECB -->|parts copied with the combined goal's period and weekdays| EU[EvaluateUsageRules] & EF[EvaluateFitnessRules] & EC[EvaluateCustomGoals]
    OBS --> UI[tiles with parts] & RC[RuleNotificationPlanner<br/>one reminder, parts muted]
```

- A combined goal is a `UsageRule` with `RuleTarget.Combined(partUids)` in `TrackingDomain.COMBINED`; its parts are
  rows of `rule_parts`, linked live by uid (C3). It is met when either part is met (C1).
- Each part is re-evaluated by its own area's pipeline as a copy with a negative id, the combined goal's period and
  weekdays (C8), so windows, zones and statuses match the rest of the app. Dated goals whose day has passed are
  evaluated as of the end of that day.
- Deleting a part pauses the combined goal (a draft with one part); deleting a combined goal deletes the `part_only`
  goals made inside it. Assumptions: [ASSUMPTIONS.md](ASSUMPTIONS.md).

## Stored goal results (GOAL-10/18/20, implemented 2026-12-07)

```mermaid
flowchart LR
    W[UsageIngestionWorker<br/>hourly] & G[GoalsViewModel<br/>refresh] --> F[FinalizeRuleResultsUseCase<br/>Mutex · progress]
    F -->|each day D up to today−2, as of the end of D| E[the four area evaluators]
    F --> R[RuleResultRepository] --> DB[(Room v11<br/>rule_results)] & DS[(DataStore<br/>final-through day)]
```

- A window is stored once it is final: it ended at least a full local day ago (C13) and screen time / Health Connect
  data was refreshed after its end. Results are inserted with IGNORE, so a stored result never changes; only
  `recalculate()` (GOAL-19) replaces them.
- No cursor means the first run: the backfill over all history (`BACKFILL`), written in 31-day batches with the cursor,
  so a killed run resumes. Later runs write `FINAL` results only for goals that existed when the window ended.
- Each result carries a JSON snapshot of the goal's definition and, for combined goals, the part that met it.
  `rule_results` has no foreign key: results outlive a deleted goal.

## Threading

- Coroutines everywhere. Room and DataStore are main-safe. `queryEvents` runs on the injected IO dispatcher and
  sessionization on Default.
- ViewModels use `viewModelScope`, and flows are exposed with `stateIn(WhileSubscribed(5_000))`.
- Durable background work uses WorkManager. The ingestor is a `@Singleton` with a `Mutex`, so the worker and the UI
  never interleave.

## Error handling

- No access → explicit UI state (`TodayUiState.NoUsageAccess`), never an exception.
- An empty OS log never deletes stored data (`IngestResult.NothingNew`).
- Worker failures → `Result.retry()` with exponential backoff (max 3 attempts). The next hourly run tries again anyway.
- Diagnostics (D-4, `core:data` `DiagnosticsRepository`): every worker records how its run ended (`recordRun`);
  uncaught exceptions are kept on the phone as class names and code lines; `ApplicationExitInfo` is read for the
  report. Settings › Diagnostics shows it and shares it only on request. See ADR-0004.
- The 15-minute rule check runs only while an enabled goal can notify (`core:work` `RuleCheckScheduler`, followed by
  `WorkInitializer`); the hourly ingestion always runs (ARCH-05 A).
## Persistence & migrations

- Room schema JSON is exported to `core/database/schemas` and committed.
- Every schema change = version bump + migration (prefer `AutoMigration`) + `MigrationTest`.
- `fallbackToDestructiveMigration` is **forbidden**: history older than the OS log exists only here.
- Data safety (D-2, `core:database` `safety/`): `DatabaseFiles.copyBeforeUpgrade` copies the file before Room
  opens an older schema (RES-02); `KeepDamagedOpenHelperFactory` moves a damaged file aside instead of deleting it
  (RES-01). Copies live in `noBackupFilesDir/db-copies`. `DatabaseBackupRepository` (`core:data`) writes a
  `VACUUM INTO` backup to a user-picked file and restores a checked one, then the app restarts.
- Writes rely on Room's table invalidation to update screens; an ingestion run that finds nothing new writes no row
  (ARCH-06), so open queries are not re-run. Screens tick the clock only on resume (ARCH-07).
## Time

- Days are `LocalDate` in the **current** zone (`TimeSource.zone()`), never UTC. A session is assigned to the day it
  happened in, and sessions are split at local midnight.
- `TimeSource` is injected so tests control "now" and the zone.
- Clock-ahead rule (RES-07): sessions dated after today, recorded while the clock was ahead, are kept but every range
  query of `UsageRepository` ends at the end of today, so they appear only when their day arrives.
## Security & privacy

- **On-device processing.** The app has no INTERNET permission or backend; Android-managed cloud backup and device transfer are configured separately under DATA-17.
- One special access (Usage access), requested with an explanation. No `QUERY_ALL_PACKAGES`.
- Android Auto Backup includes the database (encrypted by Google's backup). The user can disable it in system settings.
- Planned exports (M4) leave the sandbox only to a location the user explicitly picks; optional password encryption (DATA-12).
- Future permissions (POST_NOTIFICATIONS, SYSTEM_ALERT_WINDOW) are added only with their feature (GOAL-06/07).
- MF: Health Connect read permissions for steps and exercise, plus optional history and background reads.
  Read only; the data stays on the phone and is part of Android backup with the rest of the database (ADR-0015).
  Exception (HCD-09, H4): cycle tracking and sexual activity are in `health_sensitive.db`, excluded from backup and
  device transfer (`backup_rules.xml`, `data_extraction_rules.xml`, checked by `BackupRulesTest`).

## Planned reliability contracts

TRK-13 publishes recoverable refresh and permission states. TRK-14 preserves restored and uncertain days and validates transaction/checkpoint boundaries. RANGE-11/13 reconcile viewing-zone intervals and shared refresh; raw recorded dates and reduced daily dates remain in storage. INFRA-05 enforces module edges and INFRA-14 verifies populated migrations. [Plan](PLAN.md) · [Backlog](BACKLOG.md)
