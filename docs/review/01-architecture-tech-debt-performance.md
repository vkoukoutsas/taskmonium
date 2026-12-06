# 01 — Architecture, tech debt and performance

- **Reviewed at:** commit `3b77a8c` (2026-12-01). Review only; no code changed.
- **Progress:** done — covered docs, build config/toolchain, detekt suppressions, rule model and evaluators,
  usage DAO/repository/period use case, ingestion + sessionizer, Health Connect sync, workers and notifications,
  startup, Compose lists/icons, strings, schema, module boundaries, tests, and the status of the earlier review.
  Not covered in depth: individual Compose screen layouts (see 04), security of receivers/backup (see 02).

## Summary

The architecture is sound for its size (~15k lines): clean layering, pure and well-tested core logic (284 JVM
tests), real migrations with JVM migration tests, and a careful history-preserving ingestion. The debt is in
**cost**, not structure: background work wakes the app ~120×/day (ARCH-05), every screen aggregates raw sessions
live and every tick rebuilds the whole reactive tree (ARCH-03/06/07), and Health Connect is re-read in full on
each run (ARCH-09). The rule model (one type for three domains) is the main complexity hotspot (ARCH-01/02). The
riskiest SQL and all background code are untested while instrumentation is frozen (ARCH-12). Count of
`@Suppress`/`@file:Suppress`: 39 annotations (38 in `src/main`): 10 `CyclomaticComplexMethod` (9 of them in rule
code), 11 `TooManyFunctions`, 9 `ReturnCount`, 3 `LongParameterList`, 1 `LongMethod`, plus exception-handling and
deprecation suppressions; concentrated in goals/rules code.

## Findings

### ARCH-01: One `UsageRule` type for three domains is reaching its complexity limit
- **Severity / value:** medium · **Effort:** M (staged) to L (full)
- **Evidence:** `core/model/.../UsageRule.kt:19-92` (one data class with fields that only apply to one domain:
  `reminderMinute`, `archivedAt`, `targetLabel` as custom name; `problems()` has 3 cross-domain `if`s, `:56-58`);
  `RuleTarget` has 6 variants and every consumer has an exhaustive `when` with "not mine → 0/false" branches
  (`RuleTarget.appliesTo` `:279-284`, `EvaluateUsageRulesUseCase.usedMillisFor` `:91-100`,
  `EvaluateFitnessRulesUseCase.used` `:97-108`, `ObserveRuleProgressUseCase.describe` `:62-87`). The detekt
  suppressions cluster here: 39 `@Suppress` in total, of which 10 `CyclomaticComplexMethod` and 9 of those in
  rule code (`UsageRule.problems`, `Mappers.kt:128`, `RuleText.kt:76`, `GoalsScreen.kt:137,317`,
  `GoalsViewModel.kt:285`, `RuleEditorViewModel.kt:274,411`, `RulePeriodSection.kt:48`); 11 `TooManyFunctions`,
  9 `ReturnCount`. `feature:goals` is the largest module (~2,900 non-blank lines; `GoalsScreen.kt` 607).
- **Why it matters:** each new domain (the backlog already plans more metric kinds) touches ~10 `when`s across 5
  modules plus the editor, and the "irrelevant field" combinations (`reminderMinute` on a screen-time limit,
  `period = Once` on fitness) are only caught at runtime by `problems()`. The persisted shape is fine (one table,
  text keys, no migration for new metrics — ADR-0016 chose this deliberately); the pain is in the Kotlin model.
- **Options:**
  A) Keep as is, accept suppressions. Zero cost; complexity grows linearly with every metric.
  B) Keep one table and one `UsageRule` row type, but introduce a per-domain strategy in `core:domain`
     (`RuleDomainHandler { matches(rule); observeUsed(rules, windows, clock); validate(rule); describe(rule) }`,
     one implementation per `TrackingDomain`, injected as a Hilt multibinding `Set`). `ObserveRuleProgressUseCase`
     iterates handlers; adding a domain = adding a class. Also removes the triplicated pipeline (ARCH-02).
  C) Full sealed hierarchy `UsageRule.ScreenTime / Fitness / Custom` with domain-specific fields. Strongest typing,
     but touches the mapper, editor, export format and ~60 tests; large for a solo project.
- **Recommendation:** B, done opportunistically before the next new metric/domain. Keep the Room/entity shape.
- **Decision needed from the owner:** yes — is another tracking domain (or more metric kinds) on the 12-month
  roadmap? If yes, do B first; if not, A is acceptable.

### ARCH-02: The three rule evaluators duplicate one reactive pipeline
- **Severity / value:** medium · **Effort:** S–M
- **Evidence:** `EvaluateUsageRulesUseCase.kt:44-61`, `EvaluateFitnessRulesUseCase.kt:50-64`,
  `EvaluateCustomGoalsUseCase.kt:34-50` are the same shape: `observeRules().filter{domain}` +
  `userPreferences.map{weekFields(Locale.getDefault())}` + `flatMapLatest` + one `combine` per distinct window.
  `ObserveRuleProgressUseCase.kt:47-59` then combines all three with apps and categories.
- **Why it matters:** each `ObserveRuleProgressUseCase` subscription opens the rules query 3×, the preferences
  DataStore 3×, plus apps, categories and N window queries. A bug fix (e.g. week start, `Locale.getDefault()`
  read once per emission and not reacting to a locale change, archived filtering applied only to custom goals) must
  be made three times. `Locale.getDefault()` in the domain layer also makes tests locale-dependent.
- **Options:** A) Extract a shared `observeWindows(domain, clock) { window -> Flow<T> }` helper (small, keeps the
  three classes). B) Fold into the per-domain strategy of ARCH-01-B. C) Leave it.
- **Recommendation:** A now (half a day), B later if ARCH-01 goes ahead. Inject week fields/locale via one flow.
- **Decision needed from the owner:** no.
- **Status:** A done 2026-12-06: `RuleWindows.kt` holds the one pipeline (`observeRuleSet`: rules + week fields, the
  locale read in one place; `RuleSet.evaluateWindows`: one data flow per distinct window). The three evaluators keep
  their constructors and expose `forRuleSet`; `ObserveRuleProgressUseCase` observes the rules and preferences once
  instead of three times. `RuleWindowsTest` covers distinct windows, selection and the week setting.

### ARCH-03: Every usage screen aggregates raw sessions live; the year view runs ~16 re-executing queries
- **Severity / value:** medium (grows with history) · **Effort:** M
- **Evidence:** `UsageSessionDao.kt:18-28` — every total uses a correlated `NOT EXISTS` sub-query per row to count
  "opens"; `GetPeriodUsageUseCase.kt:63-69,108-114` — a Year view combines app list (GROUP BY over the whole year),
  total, previous-year total, 12 month totals and first day = ~16 Room `Flow`s, each re-run on *every* write to
  `usage_sessions` (every ingestion, hourly worker, every resume). Monthly/weekly rules add their own window
  queries (`EvaluateUsageRulesUseCase.kt:55-58`). Entity comment estimates ~100k rows/year
  (`UsageSessionEntity.kt:11`); there is no rollup table and no retention (`UsageSessionDao.kt:225` TODO DATA-02).
  The earlier review asked to measure this (IMPLEMENTATION_REVIEW R7) — still not measured. App Detail still
  aggregates *all* apps for the range and filters to one package in Kotlin (`GetPeriodUsageUseCase.kt:56-58`).
- **Why it matters:** fine today with weeks of data; after 2–3 years the year view and "last year" comparison
  scan 200–300k rows ×16 with a sub-query each, on every refresh. Likely hundreds of ms of DB work per resume and
  a visible jank/battery cost while a screen is open during ingestion.
- **Options:**
  A) Measure first: a JVM/Robolectric benchmark with 300k synthetic rows + `EXPLAIN QUERY PLAN` (no device needed,
     respects the TRK-09 freeze). Cheap and settles the question.
  B) Add a derived `daily_app_totals(day_epoch, package, ms, opens)` table maintained inside the ingestion
     transaction; use it for Month/Year buckets and closed days, raw sessions only for today/edges. Needs a
     migration + instrumented migration test (pending under the freeze).
  C) Cheaper SQL: store an `is_start` flag at ingestion time (sessionizer already knows) instead of the correlated
     sub-query; and merge the 12 month queries into one `GROUP BY` query with month boundaries passed in.
- **Recommendation:** A now; C if A shows >50 ms per query at 300k rows; B only if C is not enough. Note B and C
  are schema changes — batch them with the next planned migration (DATA-06 provenance).
- **Decision needed from the owner:** yes — what history depth must stay fast (1 year? 5 years?), and is a
  retention setting (DATA-02) wanted at all?
- **Status:** A done 2026-12-06 (`core:database` `LargeHistoryMeasurementTest`, 300,030 synthetic sessions over 3
  years, 80 apps, warm desktop JVM). Every range query reads `usage_sessions` through an index (`EXPLAIN QUERY PLAN`,
  asserted). Timings per query: year app list ~1.0 s, year total ~0.9 s, previous-year total ~0.9 s, the 12 month
  totals ~1.0 s together, first day 1 ms, today's app list 5 ms, one app's year sessions ~0.1 s. **Year view ≈ 3.7 s
  of database work**, far above the 50 ms per query threshold. The cost is the correlated "opens" sub-query: the same
  year total without it takes ~28 ms. A `LAG()` window rewrite (no schema change) counts the same opens (asserted)
  but only reaches ~0.3–0.4 s; an extra `(package_name, end_ms)` index changed nothing. The year queries scan one
  year of rows, so the cost comes from one year of history (~100k sessions), whatever the retention. **Next: C**,
  a stored `is_start` flag set by the sessionizer, in the next migration (with the DATA-06 provenance columns if
  that comes first). The answer to the history-depth question no longer changes the fix.
- **C done 2026-12-06 (code, JVM tests written; not run yet):** schema 6 adds `usage_sessions.is_start`.
  `MIGRATION_5_6` fills it once with the old rule (`CONTINUES_A_PIECE` in `dao/SessionStarts.kt`, shared with the
  DAO), so opens counts are unchanged. `UsageSessionDao.insertAll` recomputes the flag for the inserted days and the
  day after (`markStarts`), which covers midnight splits and a refresh continuing a piece across its cutoff. The
  range queries read the flag (`OPENS_IN_RANGE`) instead of a sub-query per row. Tests: `MigrationJvmTest` 5→6
  (chained pieces, midnight, other apps) and 1→6, `UsageSessionDaoJvmTest.storedStartFlagFollowsLaterRefreshes`,
  and `LargeHistoryMeasurementTest` asserting that the flag counts the same opens as the old sub-query on 300k
  sessions. Pending: the new timings (next JVM run) and the instrumented `MigrationTest` (TRK-09 freeze). DATA-06's
  provenance columns were not ready, so they will need their own migration.

### ARCH-04: Dead "recorded-day" query API in the usage repository and DAO
- **Severity / value:** low · **Effort:** S
- **Evidence:** `UsageRepository.observeDailyUsage / observeDayTotals / observeAppDayTotals / observeSessions /
  observeMonthTotals` (`UsageRepository.kt:30-52`) and their DAO queries (`UsageSessionDao.kt:72-124,199-219`)
  have no callers in any `src/main` (only the fake `TestUsageRepository`). The DAO comment itself says screens use
  range queries instead (RANGE-11). `ARCHITECTURE.md` sequence diagram still shows `observeDailyUsage`.
- **Why it matters:** two semantics (recorded-zone date vs viewing-zone instants — the R2 drift from the earlier
  review) remain available, so a new feature (e.g. export, DNT) can pick the wrong one; they also force the fakes to
  implement them.
- **Options:** A) Delete them now. B) Keep for DNT/export, mark `@Deprecated` with the reason.
- **Recommendation:** A; re-add a recorded-day query if export needs it, with a test that names the semantics.
- **Decision needed from the owner:** no.
- **Status:** A done 2026-12-01: the five repository methods, their DAO queries, row classes, mappers and the
  `DayTotal`/`MonthTotal` models are gone; DAO tests use the range queries; ARCHITECTURE.md updated.

### ARCH-05: The 15-minute rule check wakes the app 96×/day and runs a full ingestion each time
- **Severity / value:** high (battery / Play "excessive wake-ups" vitals) · **Effort:** S–M
- **Evidence:** `RuleCheckWorker.kt:39-41` (15 min, no constraints, scheduled unconditionally in
  `WorkInitializer.kt:25-29`); `CheckRuleNotificationsUseCase.kt:36-46,61-66` — with any enabled screen-time rule
  it calls `usageRepository.refresh()` (full ingestion) and with fitness rules a Health Connect `sync()`, every run.
  The hourly `UsageIngestionWorker` (`UsageIngestionWorker.kt:47-51`) keeps running too, so with rules there are
  ~120 ingestions/day plus UI refreshes. Without enabled rules each run still cold-starts the process (Hilt graph,
  Room open, DataStore read) only to read the rules table — the comment "cheap" ignores process start.
- **Why it matters:** this is the app's largest recurring background cost. Each ingestion re-reads the OS log from
  the start of the last run's day, re-sessionizes and rewrites today's rows (ARCH-06). Android Vitals / battery
  usage screens attribute this to the app, and users of a "digital wellbeing" app watch that number.
- **Options:**
  A) Schedule the rule check only while at least one enabled rule with a notification exists (enqueue/cancel from
     `UsageRuleRepository` writes); drop the hourly ingestion worker when the rule check runs (it already ingests).
  B) A + adaptive cadence: 15 min only while a limit is between ~60 % and 100 % or a reminder is due within the
     next hour; otherwise 60 min. Needs a one-time request chain instead of a fixed periodic one.
  C) Exact alarms for reminders (CUS-08 reminder times) and the periodic job for limits only. Needs
     `SCHEDULE_EXACT_ALARM`/`USE_EXACT_ALARM` justification — Play restricts it; not recommended.
- **Recommendation:** A now (S), B when limits get real users (M). Measure with `adb shell dumpsys jobscheduler`
  / Battery Historian on the reference device after the TRK-09 freeze.
- **Decision needed from the owner:** yes — is "a limit warning may arrive up to ~60 min late when you are far
  from the limit" acceptable in exchange for fewer wake-ups?
- **Status:** A done 2026-12-01 (D-6): `RuleCheckScheduler` enqueues the 15-minute rule check only while an enabled
  goal can notify (an alerting "At most" goal, or a personal goal with a reminder) and cancels it otherwise;
  `WorkInitializer` follows that from the rule list. The hourly ingestion worker stays (dropping it was the other
  option).

### ARCH-06: Each ingestion rewrites today and touches the `apps` table, invalidating every open query
- **Severity / value:** medium · **Effort:** S
- **Evidence:** `UsageIngestor.kt:70-77,121-134` — every run queries from the start of the last run's day,
  deletes and re-inserts all sessions from the cutoff (`UsageSessionDao.kt:45-49`), and `refreshMetadata` does one
  PackageManager IPC per package seen plus an unconditional `UPDATE apps …` per package (`AppDao.kt:27-32`).
  Room invalidates by table, not by changed value, so every run re-emits all `apps` and `usage_sessions` flows
  (rule progress, Today, App Detail, Categories) even when nothing changed. `TRK-08` TODO
  (`UsageEventsDataSource.kt:33`) — API 35+ `UsageEventsQuery` event-type filter not used (minSdk 31 so needs a
  version branch).
- **Why it matters:** multiplies ARCH-03 (all screen queries re-run) and ARCH-05 (background cost). Also grows
  the autoincrement id and WAL churn for no data change.
- **Options:** A) Skip writes when the recomputed sessions equal the stored ones for the cutoff window (compare
  count + checksum in the same transaction); `UPDATE … WHERE` only when a column actually differs; cache
  `appInfo` per process for packages already known. B) Also adopt the TRK-08 event-type filter on API 35+.
  C) Leave it.
- **Recommendation:** A (cheap, no schema change), then B.
- **Decision needed from the owner:** no.
- **Status:** A done 2026-12-01 (D-6): `UsageSessionDao.replaceFrom` compares the stored sessions from the cutoff with
  the new ones and writes nothing when they match; `AppDao.updateMetadata` only updates rows whose metadata changed;
  `UsageIngestor` caches app info for 6 hours. A run that finds nothing new invalidates no query
  (`UsageIngestorTest`).

### ARCH-07: The clock "tick" is used as a cache-buster, so every tap rebuilds the whole rule-progress tree
- **Severity / value:** medium · **Effort:** S
- **Evidence:** `GoalsViewModel.kt:249-272` — `observeClock(ticks).flatMapLatest { observeRuleProgress(snapshot) … }`;
  `write {}` (`:349-354`), `quickLog` (`:327-334`) and `Resumed`/`refresh()` (`:288-291,365-378`) all emit a tick.
  `ObserveClockUseCase.kt:44-57` also emits on every `lastRefreshedAt` change. Each emission tears down and
  re-subscribes rules ×3, preferences ×3, apps, categories, rule order, fitness status and every window query
  (including month-to-date `usage_sessions` aggregates). One resume = tick + refresh-done tick + checkpoint change
  ≈ 3 full rebuilds; one "+1" tap on a personal goal = full rebuild although Room would re-emit `goal_entries`
  on its own. Same pattern in Today, App Detail, Fitness, Categories (`ObserveClockUseCase` callers).
- **Why it matters:** wasted DB work and UI latency grows with rule count and history (ties into ARCH-03). On
  quick-log the snackbar/tile update waits for the slowest query of an unrelated domain.
- **Options:** A) Emit ticks only on resume and at day change; rely on Room invalidation after writes; add
  `distinctUntilChanged { a, b -> a.today == b.today && a.zone == b.zone }` for consumers that only need the date.
  B) Split "now" (needed for rolling windows' upper bound) from "today": recompute rolling bounds without
  re-subscribing. C) Keep.
- **Recommendation:** A (half a day, covered by existing ViewModel tests). B only if profiling shows a need.
- **Decision needed from the owner:** no.
- **Status:** A done 2026-12-01 (D-6): screens tick the clock only on resume; writes rely on Room's table invalidation
  (Goals, Today, Fitness, Categories, App detail). The 300k-session measurement is done (see ARCH-03 status): fewer
  re-runs matter because each year query costs ~1 s. **Rest done 2026-12-06:** `distinctByDate()` (core:domain
  `PeriodClock.kt`) on the date-only consumers, Categories and Category detail: a resume, a refresh or an unrelated
  preference change no longer re-subscribes their queries for a calendar period (rolling windows still follow every
  reading). Today, Goals, Fitness and App detail keep every reading on purpose: they show something that depends on
  "now" (staleness banner, the current hour bar, comparison with the previous period up to the same time).

### ARCH-08: Logging from a notification evaluates every rule of every domain
- **Severity / value:** low–medium · **Effort:** S
- **Evidence:** `LogFromNotificationUseCase.kt:21` — `observeRuleProgress(clock).first()` (screen time + fitness +
  custom, all windows) to find one custom goal, inside a `BroadcastReceiver.goAsync()` (~10 s budget) in
  `GoalLogReceiver.kt:33-46`. The receiver also hardcodes `Dispatchers.IO` (`:51`) and keeps its "already
  handled" tokens only in process memory (`:50`), so a double tap across a process death logs twice.
- **Why it matters:** a cold process start + a year-scale aggregate query can approach the receiver budget on a
  slow phone; the tap feels laggy. Inconsistent with the injected-dispatcher rule (`ARCHITECTURE.md` Threading).
- **Options:** A) Evaluate only the one custom rule (`EvaluateCustomGoalsUseCase` for that rule's window).
  B) Persist the handled token in the existing notification log DataStore. C) Both.
- **Recommendation:** C; both are small.
- **Decision needed from the owner:** no.
- **Status:** C done 2026-12-01: `LogFromNotificationUseCase` evaluates only custom goals and records
  `"<token>|logged"` in the notification log before logging (a lost step after a crash beats a double one); the
  receiver leaves an already-handled reminder alone and uses the injected application scope and IO dispatcher
  (`CustomGoalsTest`, new restart case). Pending on a device: tap "Done" on a reminder.

### ARCH-09: Health Connect sync re-reads two days and one aggregate per activity on every run; deletions never propagate
- **Severity / value:** medium · **Effort:** M
- **Evidence:** `HealthConnectSync.kt:64-70` (catch-up always starts at least at yesterday 00:00);
  `:226-242` (one `stepsDuring` aggregate call per session, every run); `:199-203` upserts all hours even when
  unchanged (re-emits fitness flows). Called hourly by `FitnessSyncWorker`, every 15 min by the rule check when a
  fitness rule exists (`CheckRuleNotificationsUseCase.kt:66`), and on Goals/Fitness resume
  (`GoalsViewModel.kt:372-373`). ADR-0015 / `HealthConnectSync.kt:30`: "nothing imported is ever deleted".
- **Why it matters:** Health Connect enforces per-app read quotas, stricter in the background; ~100 runs/day ×
  (2 step reads + 1 session read + N per-session aggregates) is the pattern that produces `RateLimited`. And a walk
  the user deletes or edits in Fit/Samsung Health stays in Taskmonium forever, so goals can count deleted data.
- **Options:** A) Use the Changes API (`getChangesToken`/`getChanges`) for incremental sync after the history
  import: reads only what changed, and delivers deletions (apply them as deletes — needs an owner decision because
  it reverses "never delete"). B) Keep the window approach but cache per-session steps by `lastModifiedMs` and skip
  unchanged hours. C) Keep, but throttle the rule-check sync to hourly.
- **Recommendation:** C immediately (part of ARCH-05), A as the target design.
- **Decision needed from the owner:** yes — should deletions/edits in Health Connect remove or change data already
  imported into Taskmonium (mirror semantics), or is "imported data is kept forever" the product promise?

### ARCH-10: Startup — no Baseline Profile, and WorkManager work is (re)enqueued in every process start
- **Severity / value:** medium · **Effort:** S (enqueue) / M (profiles)
- **Evidence:** `app/build.gradle.kts:63` TODO(INFRA-09) — no `baselineprofile` module, no `profileinstaller`;
  `TaskmoniumApplication.kt:27-31` calls `WorkInitializer.initialize()` on every `onCreate`, which is also every
  background process start (each worker run, each `GoalLogReceiver` tap): `WorkManager.getInstance` + 3
  `enqueueUniquePeriodicWork(UPDATE)` (each a write to WorkManager's own DB) + channel creation, on the main
  thread. StrictMode is a TODO (`:30`). Positives: single Activity, splash kept only until one DataStore read,
  WorkManager default initializer removed, R8 full mode with resource shrinking on release.
- **Why it matters:** Compose apps without a Baseline Profile typically start 20–30 % slower and jank on first
  scroll until ART has profiled them (days after each update). The per-process enqueue adds main-thread disk I/O to
  every cold start and every background wake-up.
- **Options:** A) Guard the enqueue with a stored "schedule version" (only enqueue when it changes), or move it
  off the main thread. B) Add a `:baselineprofile` module (Macrobenchmark) generating a startup + Today scroll
  profile; this needs a device or emulator run — schedule after the TRK-09 freeze, on an emulator, not the owner's
  phone. C) Enable StrictMode in debug (INFRA-10) to catch main-thread I/O.
- **Recommendation:** A and C now (S); B before the first public release.
- **Decision needed from the owner:** no (B needs an emulator slot after 2026-12-07).
- **Status:** A + C done 2026-12-01: `WorkInitializer` runs on the application scope (IO) and enqueues only when
  its stamp (`SCHEDULE_VERSION` + app version code) changed (`WorkInitializerTest`, 2 tests); debug builds enable
  StrictMode with log penalties. B (Baseline Profile) is open: it needs an emulator after the TRK-09 freeze.
  Pending on a device: read the StrictMode log of a debug cold start.

### ARCH-11: App icons are decoded on every bind with no cache
- **Severity / value:** low–medium · **Effort:** S
- **Evidence:** `core/ui/.../AppIcon.kt:27-43` — `produceState` + `PackageManager.getApplicationIcon(...).toBitmap()`
  per composition, no cache (TODO PERF-01). Used in every app row of Today, App Detail, Categories, rule tiles and
  pickers. Also uses `Dispatchers.IO` directly instead of the injected dispatcher.
- **Why it matters:** scrolling a list of ~50 apps re-decodes icons as rows re-enter the viewport (binder IPC +
  bitmap allocation + GC); rows flash the generic Android icon first. Visible on mid-range phones.
- **Options:** A) A process-wide `LruCache<String, ImageBitmap>` keyed by package+size (~2 MB). B) Coil with a
  `PackageManager` fetcher (new dependency). C) Keep.
- **Recommendation:** A (no new dependency).
- **Decision needed from the owner:** no.
- **Status:** A done 2026-12-01: `AppIcon` keeps decoded icons in a 4 MB `LruCache` keyed by package and pixel size
  and starts from the cached bitmap. Not measured on a device (TRK-09 freeze); the direct `Dispatchers.IO` stays.

### ARCH-12: The riskiest SQL and all background code have no JVM tests while instrumentation is frozen
- **Severity / value:** high · **Effort:** M
- **Evidence:** 284 JVM `@Test` vs 11 instrumented. `UsageSessionDaoTest` (range clipping, `IS_START` "opens",
  `replaceFrom` trimming — the history-preserving write) exists only in `core/database/src/androidTest`, frozen by
  AGENTS.md TRK-09 until ≥ 2026-12-07; the JVM Robolectric DAO suite covers categories, fitness, goal entries and
  migrations but not usage sessions. `core:work` (workers, `RuleNotifier`, `GoalLogReceiver`, `WorkInitializer`)
  has **zero** tests although `work-testing` and Robolectric are already on its test classpath
  (`core/work/build.gradle.kts`). `AppNavigationTest` is `@Ignore`d (INFRA-06). Kover is declared but not applied
  (`build.gradle.kts:17`, CI TODO INFRA-08), so there is no coverage number.
- **Why it matters:** the one write path that can destroy history (`replaceFrom`) and the user-visible numbers
  (opens, clipped totals) are only verified on a device that cannot be used; notification and worker regressions
  (ARCH-05 changes) would ship untested.
- **Options:** A) Port `UsageSessionDaoTest` to Robolectric (the `MigrationJvmTest` pattern already works on
  Windows) and keep the instrumented twin. B) Add `TestListenableWorkerBuilder` tests for the three workers and a
  Robolectric test for `RuleNotifier`/`GoalLogReceiver`. C) Apply Kover with a modest gate on `core:data` and
  `core:domain` only.
- **Recommendation:** A and B now (they are allowed under the freeze), C after.
- **Decision needed from the owner:** no.
- **Status:** A done 2026-12-01: `UsageSessionDaoJvmTest` (Robolectric, 9 tests: `replaceFrom` trimming and
  idempotence, range clipping, opens, exclusions, month totals); the instrumented twin stays. B mostly done
  2026-12-01: `WorkerResultTest` (ingestion and fitness-sync results: success, retry, give up after 3, fitness
  off) and `RuleNotifierTest` (permission, channel per area, log action, cancel). Still without tests:
  `RuleCheckWorker`, `FitnessHistoryImportWorker` (concrete use case / sync class; needs a fake or Hilt test),
  `GoalLogReceiver` (Hilt entry point) and `WorkInitializer`. C (Kover gate) open.

### ARCH-13: User-facing text lives in Kotlin across model, domain and UI layers
- **Severity / value:** medium (blocks localisation; Play listing in more than one language) · **Effort:** M–L
- **Evidence:** 1 `stringResource` call and 117 `Text("…")` literals in `src/main`; `app/src/main/res/values/
  strings.xml` has 5 strings. Text is also built below the UI: `core/model/RuleTexts.kt`, `PeriodLabels.kt`,
  `core/domain/CustomNotificationTexts.kt`, `FitnessNotificationTexts.kt`, `ObserveRuleProgressUseCase.kt:75-89`
  ("Deleted category", "All screen time"), `GoalsViewModel.kt:391-406` (snackbars).
- **Why it matters:** each new screen adds more literals; retrofitting is linear in UI size and the domain/model
  text builders can't use Android resources at all. Plurals and number formats are hand-written.
- **Options:** A) Decide "English only for v1" explicitly and stop here (acceptable for a personal / beta app).
  B) Move UI literals to `strings.xml` per feature module; have domain return typed values (enum + args) and map to
  resources in `core:ui`/`core:work`. C) B, but only for notifications and Play-visible screens first.
- **Recommendation:** A for now, but adopt B's rule for **new** code (no new text in `core:model`/`core:domain`);
  do the migration before any localisation.
- **Decision needed from the owner:** yes — is localisation (e.g. Greek, German) planned for the first public
  release?

### ARCH-14: Rule storage carries legacy names and split state that export/import will have to untangle
- **Severity / value:** medium (cost lands on DATA-04/05 export/import) · **Effort:** S if batched with the next
  migration
- **Evidence:** `UsageRuleEntity.kt:52` column `minutes_per_day` now holds steps, sessions, custom counts and
  period totals; `target_label` doubles as a custom goal's *name* (`:44`, `UsageRule.kt:33`, `problems()` `:62-66`);
  `RuleTarget.NoTarget` is encoded as a CATEGORY row with a NULL id (`Mappers.kt:127,134`); the rule *order* lives in
  the `user_prefs` DataStore as a joined uid string (`UserPreferencesDataSource.kt:55-59`), not in Room, so it is
  neither transactional with rule writes nor pruned when rules are deleted. Unknown rows from a newer version are
  silently dropped by the mapper (`Mappers.kt:101,110,113-125`) — good for forward compatibility, but they also
  vanish from ordering and from any future export written by the older version.
- **Why it matters:** the export format (EXPORT_FORMAT.md) and any future web/import consumer will mirror these
  names or need translation code forever; split state means a restore can bring back rules without their order or
  vice versa.
- **Options:** A) In the next planned migration (DATA-06 provenance) rename `minutes_per_day`→`amount`, add
  `name` for custom goals, add `sort_key` to `usage_rules`, add an explicit `NONE` target type. B) Keep the schema;
  translate in the export layer only. C) Defer until a second consumer exists.
- **Recommendation:** A, batched with DATA-06 so there is one migration + one instrumented migration test run.
- **Decision needed from the owner:** yes — confirm the next schema version may include these renames (one more
  item in the migration you will verify after the freeze).

### ARCH-15: Small index and query gaps
- **Severity / value:** low · **Effort:** S (needs a schema bump — batch with ARCH-14)
- **Evidence:** `UsageSessionDao.kt:66-67` `SELECT MAX(end_ms)` and `FitnessDao.latestSessionEnd`/`latestHourStart`
  have no supporting index (full scan; used on first ingestion and on every Health Connect catch-up,
  `HealthConnectSync.kt:67`). `GoalEntryDao.observeTotals` filters by `day` only but the index is
  `(rule_uid, day)` (`GoalEntryEntity.kt:16`, `GoalEntryDao.kt:24-28`) → full scan of `goal_entries` per window.
  `observeAppUsageInRange` with `includeExcluded=false` filters excluded apps in Kotlin after SQL
  (`UsageRepository.kt:96-98`) while the other range queries filter in SQL.
- **Why it matters:** negligible now; `activity_sessions`/`fitness_hourly` grow by ~9k rows/year from history
  import, and the catch-up runs often (ARCH-09).
- **Options:** A) `ORDER BY day_epoch DESC, end_ms DESC LIMIT 1` style queries that use existing indices (no schema
  change). B) Add indices in the next migration.
- **Recommendation:** A where possible now; B batched with ARCH-14.
- **Decision needed from the owner:** no.
- **Status:** A done 2026-12-01 (no schema change): `UsageSessionDao.latestSessionEnd` reads only the newest days on
  the `day_epoch` index (2 days of margin for zone changes); `FitnessDao.latestHourStart` and
  `GoalEntryDao.observeTotals` walk the leading key column (metric / rule_uid) with a recursive CTE, so each lookup
  uses the existing composite index; `FitnessDao.latestSessionEnd` looks at sessions started within 2 days of the
  newest start (a longer session can only make the catch-up start earlier); `observeAppUsageInRange` filters
  excluded apps in SQL (`includeExcluded` parameter). JVM DAO tests cover each. B (real indices) stays with ARCH-14.

### ARCH-16: Module boundaries are documented but not enforced, and core layers are heavier than needed
- **Severity / value:** low–medium · **Effort:** S
- **Evidence:** rules in `ARCHITECTURE.md:72-79` and `AndroidFeatureConventionPlugin.kt:8-11`; nothing fails the
  build if a feature adds `projects.core.database` (INFRA-05 open). `core:domain` exposes `api(projects.core.data)`
  (`core/domain/build.gradle.kts`) so every feature sees every repository; ViewModels mix use cases and repositories
  (e.g. `GoalsViewModel.kt:218-227`: 4 repositories + 3 use cases). `core:domain`, `core:data` and most of
  `core:common` have no `android.*` imports, yet are Android library modules with Hilt/KSP. `core:ui` depends on
  the Health Connect client and `PackageManager` (documented exceptions). `material-icons-extended` is exported as
  `api` from `core:designsystem` (large artifact; slows debug dexing).
- **Why it matters:** boundaries erode silently as the codebase grows; Android-library modules compile and test
  slower than JVM modules (Robolectric/AGP overhead) — relevant for the JVM-first test strategy.
- **Options:** A) Add a tiny Gradle check in `build-logic` that fails when a `feature:*` depends on
  `core:database|datastore|usagestats|healthconnect` or another feature (≈30 lines), or adopt the
  dependency-analysis plugin. B) Longer term, move repository interfaces + use cases into JVM modules
  (`core:data-api`, `core:domain` as `kotlin-jvm`) with Android implementations behind them. C) Replace
  icons-extended with the handful of vector assets actually used.
- **Recommendation:** A and C now; B only if build/test times become a pain.
- **Decision needed from the owner:** no.
- **Status:** A done 2026-12-01 (INFRA-05): `AndroidFeatureConventionPlugin` fails configuration when a feature's
  production dependencies include another feature or `core:database|datastore|usagestats|healthconnect|work`;
  checked with a temporary `implementation(projects.core.database)` in `feature:settings` (failed with the
  message) and removed again. C is open: about 30 non-core icons are used (Directions*, Hiking, Insights, TaskAlt,
  …), and copying their vector paths needs the Material Symbols source files; release builds already strip unused
  icons via R8, so only debug dexing is affected. B stays as described.

### ARCH-17: Toolchain on the bleeding edge with one alpha in the quality gate; minor config drift
- **Severity / value:** low–medium · **Effort:** S
- **Evidence:** `gradle/libs.versions.toml` — AGP 9.5.3, Kotlin 2.4.21, KSP 2.3.14, Gradle 9.9.3, compileSdk 37.2,
  Compose BOM 2026.11.01: all "latest stable" (good, Dependabot weekly with sensible groups). Risks: detekt
  `2.0.0-alpha.7` gates CI (`:51-52`) and its rules/config format can change between alphas; Robolectric tests run
  at `sdk = 36` (`MigrationJvmTest.kt:30`) while target is 37; Health Connect client pinned at 1.1.0 because
  `connect-testing` needs an alpha (`:31`). Drift: CI comment says Gradle 9.7 (`ci.yml`), detekt config still
  exempts `buildIntervals` (`detekt.yml`), which the sessionizer refactor split into `IntervalBuilder`; GitHub
  Actions are pinned by tag, not SHA. Positives: version catalog + convention plugins, configuration cache,
  `allWarningsAsErrors`, R8 release build in CI, `nonTransitiveRClass`.
- **Why it matters:** a detekt alpha regression or an AGP/Kotlin/KSP mismatch blocks every PR; for a solo
  maintainer each toolchain break costs hours.
- **Options:** A) Keep "latest" but let detekt failures be non-blocking until 2.0.0 final (keep spotless
  blocking). B) Pin detekt to the newest alpha that works and exclude it from Dependabot until 2.0.0. C) Fix the
  stale comments/config while touching the files.
- **Recommendation:** B + C.
- **Decision needed from the owner:** no.
- **Status:** B + C done 2026-12-01: detekt stays at 2.0.0-alpha.7 and Dependabot ignores `dev.detekt*` until 2.0.0
  final; the stale `buildIntervals` complexity exemption is removed (detekt passes without it); the CI comment no
  longer names a Gradle version. Actions were already SHA-pinned (SEC-06). Robolectric stays at `sdk = 36` until it
  supports 37.

### ARCH-18: Status of the 2026-11-30 implementation review (IMPLEMENTATION_REVIEW.md)
- **Severity / value:** info · **Effort:** —
- **Evidence / status (code-based, not device-verified):**
  - **R1 history restore** — *largely addressed in code*: `UsageIngestor.plan` (`UsageIngestor.kt:189-210`) keeps
    stored rows after `latestStoredEnd` when no checkpoint exists and records an untrusted floor. Restore/transfer
    acceptance test on a device is still *open* (frozen). Provenance (DATA-06) still open.
  - **R2 period consistency** — *addressed for screens* (RANGE-11 instant-based queries); the conflicting
    recorded-day queries remain as dead code (ARCH-04). Average denominator was decided (2026-11-30 comment in
    `GetPeriodUsageUseCase.kt:208-212`).
  - **R3 freshness** — *addressed*: `ObserveClockUseCase` (RANGE-13) shared by Today, App Detail, Goals, Fitness,
    Categories (but see ARCH-07 for its cost).
  - **R4 recoverable refresh** — *addressed in the repository* (`UsageRepository.refresh` returns `Failed`,
    cancellation rethrown, checkpoint written last).
  - **R5 what counts as foreground** — *open*, depends on TRK-09 device traces.
  - **R6 privacy copy** — not re-checked here (see 02-security-privacy-resilience.md).
  - **R7 query cost** — *open and growing*: not measured; more observers were added since (rules, fitness,
    custom). See ARCH-03/07.
  - **SET-02 ignored tests** — *fixed* (no `@Ignore` left except `AppNavigationTest`, INFRA-06 still open).
  - **P3 categories/rules slice** — *shipped* (CAT/GOAL work, `CategoryDao.deleteWithRules`, JVM tests).
- **Decision needed from the owner:** no.

## Top 5 to act on

1. **ARCH-05 — cut background wake-ups** (S): schedule the 15-min rule check only when notifying rules exist and
   drop the redundant hourly ingestion then; decide on adaptive cadence. Biggest battery and Play-vitals lever.
2. **ARCH-12 — JVM tests for `replaceFrom`/range SQL and the workers** (M): the history-destroying write path
   and all background code are unverified while instrumentation is frozen; Robolectric already works here.
3. **ARCH-03 + ARCH-07 — measure, then cut query fan-out** (S to M): benchmark 300k sessions on the JVM; stop
   using clock ticks as a cache-buster; precompute `is_start`/batch month totals if the numbers say so.
4. **ARCH-09 — Health Connect incremental sync** (M): throttle now; move to the Changes API, after deciding
   whether deletions in Health Connect should propagate.
5. **ARCH-01/02 + ARCH-14 — rule model before the next domain** (M): per-domain strategy over one shared
   pipeline, and batch the rule-schema cleanups into the next (DATA-06) migration so it is verified once.

Owner decisions collected: history depth that must stay fast + retention (ARCH-03); acceptable notification
latency (ARCH-05); Health Connect mirror vs keep-forever (ARCH-09); localisation for v1 (ARCH-13); more domains on
the roadmap (ARCH-01); include renames in the next migration (ARCH-14).

