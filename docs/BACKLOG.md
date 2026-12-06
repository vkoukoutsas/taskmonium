# Backlog

**Conventions**
- IDs are `<EPIC>-<n>` and are referenced in code as `TODO("ID")` / `TODO(ID)`. Find the code for an item:
  `git grep -n "GOAL-06"`.
- **Priority:** P1 = must-have for 1.0, P2 = should-have, P3 = later.
- **Size:** S (≤ ½ day), M (1–2 days), L (3–5 days), XL (> 1 week).
- **Milestone:** see [PLAN.md](PLAN.md).
- Promote an item to a GitHub Issue (template: `.github/ISSUE_TEMPLATE/feature.md`) when you start it.

Status: ☐ todo · ◐ partial or in progress · ☑ implementation or decision complete. Record automated, physical-device and hosted verification separately when applicable. Device and release gates are in [PLAN.md](PLAN.md) and [TESTING.md](TESTING.md).
Estimates describe focused implementation effort. Calendar time for observations and access to devices or hosted settings are separate.
Review baseline and rationale: [IMPLEMENTATION_REVIEW.md](IMPLEMENTATION_REVIEW.md).

---

## INFRA: Build, tooling, quality
| ID | Item | Pri | Size | M | Status |
|----|------|-----|------|---|--------|
| INFRA-01 | Final `applicationId` `com.vkoukoutsas.taskmonium` (irreversible after first Play upload) | P1 | S | M0 | ☑ |
| INFRA-02 | Wrapper + catalog + first green build (`assembleDebug testDebugUnitTest lintDebug assembleRelease`) | P1 | M | M0 | ☑ |
| INFRA-02b | Upgrade the toolchain (AGP 9.5.3, Gradle 9.9.3, compile SDK 37.2, Compose BOM 2026.11, lifecycle 2.11, navigation 2.10, work 2.12, AndroidX Hilt 1.4, coroutines 1.11, serialization 1.13). Migrate `hiltViewModel` to the lifecycle Compose artifact. Verified with local lint, JVM tests, and debug and release builds. | P2 | M | M1 | ☑ |
| INFRA-03 | Spotless (ktlint 1.8, IntelliJ style) on all `.kt`/`.gradle.kts` + detekt 2.0.0-alpha.7 on all modules (config migrated to 2.x); both in CI; existing findings fixed | P1 | S | M1 | ☑ |
| INFRA-03b | Enable Kotlin `allWarningsAsErrors = true` in the Android and JVM conventions. Migrate deprecated APIs and add scoped coroutine test opt-ins. Verified with local builds, JVM tests, and connected database tests on the Pixel 8 Pro. | P2 | S | M1 | ☑ |
| INFRA-03c | Upgrade Detekt to 2.0.0 stable when released | P2 | S | — | ☐ |
| INFRA-04 | GitHub primary repo: main tracks origin and push is configured. Confirm private visibility, a green hosted CI run, protected main and required PR check. Record hosted evidence | P1 | S | M1 | ◐ |
| INFRA-05 | Add a Gradle CI check for forbidden feature dependencies. Include a negative fixture and verify before adding cross-feature category and rule flows | P2 | M | M2 | ☑ |
| INFRA-06 | Managed Pixel workflow exists. Implement the app navigation journey with controlled permission state and verify the workflow executes active app AND database suites. Use a disposable install for instrumentation and report skipped tests | P1 | L | M1 | ◐ |
| INFRA-07 | Compose compiler metrics/reports behind a flag | P3 | S | — | ☐ |
| INFRA-08 | Establish Kover baseline for ingestion and domain, then enforce ≥ 80 % once fixtures cover critical branches. Publish coverage and test skips in CI | P2 | M | M2 | ☐ |
| INFRA-09 | Baseline Profile + Macrobenchmark (startup, Today scroll) | P3 | L | M5 | ☐ |
| INFRA-10 | StrictMode in debug builds (log only; ARCH-10) | P2 | S | M5 | ☑ |
| INFRA-11 | Logging (Timber) behind an interface; no crash SDK (no INTERNET permission, see ADR-0004) | P2 | S | M5 | ☐ |
| INFRA-13 | Compose screenshot tests (Roborazzi) for designsystem/core:ui | P3 | M | — | ☐ |
| INFRA-14 | With the first Room change, verify schema JSON in CI and run on-device migrations from all supported schemas using populated history, app metadata and user choices. Include retry and restored-v1 ingestion. Schema v2 (GOAL-11) landed: `MigrationJvmTest` (Robolectric) builds populated v1 files from 1.json and lets Room migrate and validate them on every JVM run (mutation-checked); device `MigrationTest` rewritten, pending the TRK-09 freeze; CI schema check and restored-v1 ingestion open | P1 | M | First schema change | ◐ |

## TRK: Usage tracking engine (core:usagestats, core:data/ingest, core:work)
| ID | Item | Pri | Size | M | Status |
|----|------|-----|------|---|--------|
| TRK-01 | Usage access check + raw event source (`UsageEventsDataSource`, `UsageAccessChecker`) | P1 | S | M1 | ☑ |
| TRK-02 | Sessionizer (resume/pause, screen-off, orphans, merge gap, midnight split) + tests | P1 | M | M1 | ☑ |
| TRK-03 | Ingestor: whole-day recompute, checkpoint, empty-log guard, metadata refresh | P1 | M | M1 | ☑ |
| TRK-04 | Hourly `UsageIngestionWorker` + `WorkInitializer` | P1 | S | M1 | ☑ |
| TRK-05 | Ingestor test with fake OS + in-memory DAO fakes + real DataStore (`UsageIngestorTest`: idempotent, open session replaced, empty log never wipes, no access, old days untouched, default exclusions) | P1 | S | M1 | ☑ |
| TRK-06 | Unlocks / pickups per day (`queryEventStats` or KEYGUARD_HIDDEN count) | P2 | S | M2 | ☐ |
| TRK-07 | Backfill days older than the raw log from daily buckets (`queryUsageStats`), flagged "approximate" | P3 | M | — | ☐ |
| TRK-08 | API 35+: `queryEvents(UsageEventsQuery)` filtered by event type | P3 | S | — | ☐ |
| TRK-09 | Seven-day Pixel 9 comparison: aggregate and top five, access/freshness, exclusions, lock/restart/midnight/split screen, and explain expected differences. Reduce unexpected results to sanitized fixtures. Seven elapsed days. Started 2026-11-30 on the owner's daily Pixel 8 Pro, the accepted device for this run. No instrumentation until TRK-09 is done and not before 2026-12-07 (AGENTS.md) | P1 | S | M1 | ◐ |
| TRK-10 | ~~Week / month trends~~ → superseded by the RANGE epic (rolling and calendar periods) | — | — | — | ➜ RANGE |
| TRK-11 | Replay PiP, travel, stale resume, quick lock/unlock and app switching. Prevent merges across device-close boundaries, define overlap accounting and validate system-surface defaults and cached labels after uninstall | P1 | L | M1 | ☐ |
| TRK-12 | ~~Hourly distribution of the day~~ → part of RANGE-03 (hourly chart for 24 h / 48 h / day) | — | — | — | ➜ RANGE |
| TRK-13 | Make foreground refresh and onboarding recoverable. Preserve cached data on failure, show permission or stale status and last successful refresh, offer retry, and propagate cancellation. Test a revoke during refresh, initial failure/retry and worker/UI concurrency. Implemented: `IngestResult.Failed` from `UsageRepository.refresh()` (never throws except cancellation), revoke-during-read → NoUsageAccess, Today status row (failed/stale, last good time, Retry), onboarding leaves without waiting for ingestion and sends Done once. JVM tests pass (bundled pass 2026-11-30); on-device check pending | P1 | M | M1 | ◐ |
| TRK-14 | Protect retained sessions from destructive recompute when a checkpoint is absent or the event window is incomplete. Current OS restore is in scope; DATA-06 handles durable provenance. Validate a populated v1 restore, short nonempty log, interruptions between session/metadata/checkpoint, repeat refresh and uncertain day coverage. Implemented without a schema change (time-based cutoff, trusted-coverage rule, `protectedUntil` floor; see USAGE_TRACKING §5). `:core:data:testDebugUnitTest` passed (34 tests, 0 skipped); instrumented `UsageSessionDaoTest` updated, pending the TRK-09 freeze; device restore via DATA-03 | P1 | L | M1 | ◐ |

## UI: App shell & navigation
| ID | Item | Pri | Size | M | Status |
|----|------|-----|------|---|--------|
| UI-01 | Adaptive scaffold (bottom bar / rail), 4 tabs, per-tab state, bar hidden on onboarding/detail | P1 | M | M1 | ☑ |
| UI-02 | Splash kept until start destination known; onboarding vs Today | P1 | S | M1 | ☑ |
| UI-03 | App-wide snackbar host (e.g. "Usage access was turned off") | P2 | S | M5 | ☐ |
| A11Y-01 | Validate chart and selected range semantics, TalkBack, 200% font size, touch targets and dialogs on reference hardware. Cover empty, partial and error states | P1 | M | M2 | ◐ |
| I18N-01 | Move UI text to `strings.xml` per module; plurals for durations; Greek translation | P2 | M | M5 | ☐ |

## DES: Design system
| ID | Item | Pri | Size | M | Status |
|----|------|-----|------|---|--------|
| DES-01 | Color scheme (teal/amber), light/dark, dynamic color | P1 | S | M1 | ☑ |
| DES-02 | Typography: tabular figures (`tnum`) for every displayed duration (`formatDurationText`, only the number part of mixed text) and for the stacked session times on App detail | P2 | S | M5 | ☑ |
| DES-03 | Final launcher icon (adaptive + themed monochrome) | P2 | S | M5 | ☐ |
| DES-04 | Components: `EmptyState`, `BarChart` (Canvas), `AppIcon`, `AppUsageRow` + previews | P1 | M | M1 | ☑ |
| DES-05 | Donut/stacked chart for category breakdown | P2 | M | M2 | ☐ |

## ONB: Onboarding (feature:onboarding)
| ID | Story | Acceptance criteria | Pri | Size | M | Status |
|----|-------|---------------------|-----|------|---|--------|
| ONB-01 | As a new user I understand why "Usage access" is needed and can grant it in one tap | Opens our toggle directly; returning with access → Today; privacy statement shown | P1 | S | M1 | ☑ |
| ONB-02 | If I revoke access later, the app tells me and offers to fix it | Today shows NoUsageAccess state with action; Settings shows status | P1 | S | M1 | ☑ |

## TODAY: Daily dashboard (feature:today)
| ID | Story | Acceptance criteria | Pri | Size | M | Status |
|----|-------|---------------------|-----|------|---|--------|
| TODAY-01 | I see today's total screen time, number of apps/opens, apps sorted by time | Refresh on open and pull-to-refresh; launchers hidden | P1 | M | M1 | ☑ |
| TODAY-02 | I can go back day by day (and jump to Today) | Never before first recorded day, never into the future; survives rotation | P1 | S | M1 | ☑ |
| TODAY-03 | ~~Seven-day mini chart on Day~~ → RANGE-03: hourly Day chart; daily bars in the separate 7d selection | See RANGE-03 | — | — | — | ➜ RANGE |
| TODAY-04 | ~~Date picker~~ → RANGE-07 (period picker: any day, week, month, year) | — | — | — | — | ➜ RANGE |
| TODAY-05 | Category breakdown on Today after CAT-01/03; reconcile against tracked non-hidden usage | — | P2 | S | M2 | ☐ |

## DET: App detail (feature:appdetail)
| ID | Story | Acceptance criteria | Pri | Size | M | Status |
|----|-------|---------------------|-----|------|---|--------|
| DET-01 | For one app: selected-period total, opens, longest session and chart; sessions or bucket rows depending on range | Main UI complete; cached label and history after uninstall are tracked in TRK-11 | P1 | M | M1 | ☑ |
| DET-02 | Hide/unhide an app from totals | Immediate effect on Today | P1 | S | M1 | ☑ |
| DET-03 | Assign or clear a category from App Detail (single app path from CAT-03) | Assignment immediately updates group totals, including Uncategorized. Implemented: Category row → picker sheet (categories, Uncategorized, New category). JVM tests pass | P1 | S | M2 | ◐ |
| DET-04 | Set goal/limit from detail (needs GOAL-02) | Implemented: "Add a goal or limit for this app" opens the editor prefilled; category detail has the same for the category | P2 | S | M3 | ◐ |
| DET-05 | Show applicable app, category and total rules with progress on App Detail | Social 60 min and Instagram 20 min appear together with the nearest threshold. Distinguish unavailable usage from zero. Implemented: "Goals & limits today" lists the app's own, its category's and total rules with today's progress (whatever period the chart shows), "Nearest limit" on the open cap with the least time left; hidden apps explain they don't count. JVM test covers app/category/total and nearest | P1 | M | M3 | ◐ |

## RANGE: Time ranges & periods (feature:today, feature:appdetail, core:data, core:domain)
Spec: [features/time-ranges.md](features/time-ranges.md). Two kinds of range:
**rolling** (ending *now*: last 24 h, last 48 h), **last 7 days** (today + the 6 previous calendar days) and
**calendar** (a day, an ISO week such as
"Week 1, 2026", a month such as "September 2026", a year such as "2026"), each with previous/next navigation.

| ID | Story | Acceptance criteria | Pri | Size | M | Status |
|----|-------|---------------------|-----|------|---|--------|
| RANGE-01 | Domain model `UsagePeriod` (Day, Rolling(24h/48h), Last7Days (calendar: today + 6 previous days), Week, Month, Year) → `[from, to)` instants in the current zone, labels, previous/next, chart bucket size | Unit tests incl. DST days (23/25 h), ISO week 53, leap years, week 1 starting in the previous December | P1 | S | M2 | ☑ |
| RANGE-02 | Clipped queries per app and per bucket | Initial SQL and DAO tests delivered. Empty interval and date ownership are tracked in RANGE-11 | P1 | M | M2 | ☑ |
| RANGE-03 | Charts per period: 24 h / 48 h / Day → **hourly** bars; 7 d / Week → 7 daily bars; Month → one bar per day; Year → 12 monthly bars | Selected/current bucket highlighted; TalkBack summary per chart | P1 | M | M2 | ☑ |
| RANGE-04 | Range selector on the usage screen (Today tab): `24h · 48h · 7d · Day · Week · Month · Year`, default **Day** | Selection persisted (SavedStateHandle + DataStore for the default); app list re-sorts for the range | P1 | M | M2 | ☑ |
| RANGE-05 | Calendar navigation: ◀ ▶ moves by one period ("Week 47, 2026" → "Week 48, 2026"); "Now" chip returns to the current period; never into the future, never before the first recorded day | Bounds tested | P1 | S | M2 | ☑ |
| RANGE-06 | Show total, average, opens, top apps and previous-period change | Initial implementation delivered. Align average, baseline, partial coverage and opens with RANGE-12 | P1 | M | M2 | ☑ |
| RANGE-07 | Tap the title to pick any day, week, month or year from the recorded history span through today | Empty periods within that span are selectable and have an empty state | P2 | S | M2 | ☑ |
| RANGE-08 | Same range selector on **App detail** (history of one app per period) | Shares state with the usage screen when opened from it | P1 | S | M2 | ☑ |
| RANGE-09 | Week settings: weeks start Monday with **ISO 8601** numbering by default; option "follow my locale" (e.g. Sunday start, US numbering) | Setting changes labels and boundaries; documented | P2 | S | M2 | ☑ |
| RANGE-10 | Ranges in Categories (per-category totals per period) and Goals (per-day results over a period) | Categories after CAT-01 and RANGE-11; goal history after GOAL-10. Categories part implemented with CAT-01 (same selector, clipped viewing-zone totals); goals part open | P2 | S | M3 | ◐ |
| RANGE-11 | Reconcile tracked calendar totals and buckets in the viewing zone; keep reduced daily totals in their recorded day | A session near midnight after travel appears in the same day/month in total, chart and detail. Cover DST, empty intervals and month/year boundaries. **Decided 2026-11-30: viewing zone everywhere.** Implemented: hour/day bars clipped in Kotlin from sessions, year bars = 12 clipped SQL totals, empty windows match nothing. Daily rule evaluation and categories still use recorded days (RANGE-10). JVM tests pass (bundled pass 2026-11-30); DAO test pending the freeze | P1 | L | M1 | ◐ |
| RANGE-12 | Align averages, comparison coverage and the opens label with the reporting contract | Verify known gaps, incomplete baseline, short previous month, DST, midnight session segments and zero-duration range. **Decided 2026-11-30:** average over every elapsed day (zero days count), per-day-average comparison for 7d/Week/Month/Year ("per day"), opens = genuine starts in the range. Implemented; JVM tests pass (bundled pass 2026-11-30); DAO test pending the freeze | P1 | M | M1 | ◐ |
| RANGE-13 | Shared visible-period refresh for Today and App Detail using one clock/zone snapshot per calculation | Rolling windows advance on resume and successful refresh; current day rolls at midnight; historical choices and process restoration stay stable. Implemented: `ObserveClockUseCase` (`ClockSnapshot` on start, resume, finished refresh, successful ingestion incl. worker, local midnight) used by Today and App Detail for period, range, buckets, sessions, "today" and staleness; App Detail refreshes on resume. JVM tests pass (bundled pass 2026-11-30); on-device check pending | P1 | M | M1 | ◐ |
| RANGE-14 | Profile year-view query time and read consistency on representative history | Measure the 100,000-session case against the spec target, inspect App Detail for duplicate reads and apply query changes justified by evidence. Measured 2026-12-06 (`LargeHistoryMeasurementTest`, JVM): Year view ≈ 3.7 s, ~0.9 s per year query, almost all in the "opens" sub-query (28 ms without it). Fix: stored `is_start` flag (ARCH-03 C, schema 6 / `MIGRATION_5_6`, done 2026-12-06); new JVM timing, device timing and instrumented MigrationTest pending | P2 | M | M2 | ◐ |

## DNT: Do-not-track apps (core:data, core:database, feature:appdetail, feature:settings)
Spec: [features/do-not-track.md](features/do-not-track.md) · Decision: [ADR-0014](adr/0014-do-not-track.md).
**Hide** (DET-02) is a reversible reporting filter. **Keep daily totals** removes detailed history and contributes to Other. **Erase and exclude** removes totals and excludes future usage while active. Track again starts prospectively. Keep a policy marker to protect the selected behavior during refresh and import.

| ID | Story | Acceptance criteria | Pri | Size | M | Status |
|----|-------|---------------------|-----|------|---|--------|
| DNT-01 | Add persistent daily-totals-only and exclude-all policies, effective cutoff and reduced daily storage | DNT-04/07 can preserve privacy on re-ingestion; migration with INFRA-14; coordinate source identity with DATA-06 | P1 | M | M2 | ☐ |
| DNT-02 | Apply current privacy policy at the ingestion commit boundary. Sum only for daily-totals-only mode; exclude-all writes no usage totals or detail | Replay and race against DNT-04 and import; erased detail and excluded totals stay absent | P1 | M | M2 | ☐ |
| DNT-03 | Offer Keep daily totals and Erase and exclude in App Detail. Explain retained identifier, removed detail/rules, affected totals and limits of external erasure | Explicit confirmation, default Keep daily totals, and no promised backup deletion schedule | P1 | M | M2 | ☐ |
| DNT-04 | Convert app data and apply the new policy in one transaction | Convert or erase totals as selected, delete detail/metadata/direct rules, retain the exclusion marker, roll back on failures and prevent a stale ingest from recreating data | P1 | L | M2 | ☐ |
| DNT-05 | Validate local database and WAL cleanup for the configured SQLite setup | Test with active readers and a copied test database. Document results and scope of erasure claims before shipping destructive controls | P1 | M | M2 | ☐ |
| DNT-06 | Manage not-tracked apps in Settings with Track again and Erase and exclude | Live label or package fallback for uninstalled apps; display active policy and require confirmation for erasure | P1 | M | M2 | ☐ |
| DNT-07 | Track again from the time of confirmation; preserve retained daily totals for the earlier part of the day | No OS backfill, no restored pre-cutoff detailed history during recompute/import and no overlap with retained totals | P1 | M | M2 | ☐ |
| DNT-08 | Show Other roll-up and per-app daily totals from the reduce-detail mode | Calendar totals include Other; app/category rules exclude it; total-time rules include it for daily periods. No sessions or opens in Other | P1 | M | M2 | ☐ |
| DNT-10 | Rolling 24 h / 48 h keeps tracked headline, comparison and chart exact; show Other estimate separately | Other labelled approximate whole recorded days, no hourly bars for it. Calendar roll-ups use recorded dates | P1 | M | M2 | ☐ |
| DNT-09 | Enforce local privacy policy before export, import and mirror commits | Archives include only permitted reduced totals/policy metadata; import never revives detail across a local cutoff or totals under exclude-all; rewrite every affected mirror month | P1 | M | M4 | ☐ |

## CAT: Categories (feature:categories, CategoryRepository, GetCategoryUsageUseCase)
| ID | Story | Acceptance criteria | Pri | Size | M | Status |
|----|-------|---------------------|-----|------|---|--------|
| CAT-00 | Data model: `categories` table, `apps.category_id` FK (SET NULL), repository, grouping use case + test | — | P1 | S | M1 | ☑ |
| CAT-01 | Show daily category totals and drill-down, with Uncategorized last | Category totals reconcile with tracked, non-hidden usage. Other is separately accounted for when DNT lands. Implemented: Categories tab with the period selector (any range, viewing zone), time and share per category, unused categories listed, Uncategorized last; drill-down per category with members (unused ones too). JVM tests pass; device check pending | P1 | M | M2 | ◐ |
| CAT-02 | Seed defaults and infer first assignments once | Idempotent after retry; deleting all categories or clearing an assignment never triggers default re-seeding. Implemented: `CategoryDao.seedIfEmpty` (one transaction, only into an empty table, only uncategorized apps) + DataStore `categories_seeded`, run when Categories opens. Apps seen later are not auto-assigned (suggestion chip still open). JVM tests pass; `CategoryDaoTest` pending the freeze | P1 | M | M2 | ◐ |
| CAT-03 | Assign apps to a category: **bulk** multi-select from the category screen, single app from App detail (DET-03) | Re-assignment reflected everywhere immediately. Implemented: "Add apps" multi-select with search (apps from another category move, shown as "In Social"), remove per app, snackbar Undo; App Detail via DET-03. JVM tests pass | P1 | M | M2 | ◐ |
| CAT-04 | Category breakdown chart (Today + Categories) | — | P2 | M | M2 | ☐ |
| CAT-05 | Create / rename / recolor / reorder / delete categories | Deleting → apps Uncategorized (FK SET NULL); rules handled by CAT-07. Implemented: create (tab), rename/recolor/delete (detail), 12-color palette, duplicate names refused. New categories go last; manual reorder not built (the list sorts by time) | P1 | M | M2 | ◐ |
| CAT-06 | **History semantics v1:** category totals for past days use the app's *current* category (the query joins sessions to today's assignment); make that explicit in the UI | Info text on Categories ("Totals use current categories, also for past days"); decision recorded in ADR-0013. Implemented (footer of the Categories list) | P1 | S | M2 | ☑ |
| CAT-07 | Delete a category and resolve dependent rules atomically before enabling category rules | List affected rules. Default Disable keeps a retargetable draft with a NULL category FK. Verify rollback, SET NULL and that no enabled orphan rule remains. Implemented: `CategoryDao.deleteWithRules` (one transaction), delete dialog lists the rules with Disable rules / Delete rules; Room-on-JVM DAO tests for both paths, SET NULL and no enabled orphan. Rollback relies on Room's @Transaction (no fault-injection test) | P1 | M | Before category rules | ◐ |
| CAT-08 | (Option, decided in ADR-0013) category assignment history (`app_category_history` with effective-from day) so past days keep their original category | Only if snapshots (GOAL-10) prove insufficient | P3 | M | — | ☐ |

## GOAL: Goals & limits (feature:goals, UsageRuleRepository, EvaluateUsageRulesUseCase, core:work)
These items are the **screen-time** domain. Fitness goals use the same rule table, periods and notification planner;
their items are FIT-12/13/14. GOAL-10 snapshots and GOAL-03 history must cover both domains.

| ID | Story | Acceptance criteria | Pri | Size | M | Status |
|----|-------|---------------------|-----|------|---|--------|
| GOAL-00 | Data model + evaluation (LIMIT / MAX_GOAL / MIN_GOAL; app / category / total; weekdays) + tests | 80 % warning | P1 | S | M1 | ☑ |
| GOAL-01 | Daily progress view for app, category and total rules | Distinguish no access or stale data from zero usage. Show paused drafts and weekday status with accessible labels. Implemented: Goals tab with today's summary ("2 of 3 limits respected · 1 of 2 goals reached"), sections Limits / Goals / Not active today / Paused, bars amber at 80 % and red over a cap, "N to go" for goals; no access hides numbers ("Not measured") with an Allow action, stale (> 2 h) shows Retry; merged TalkBack labels. JVM tests pass; device check pending | P1 | M | M3 | ◐ |
| GOAL-02 | Rule editor for app, category and total | Validate 1–1440 min, at least one active day, valid target/type and enablement in editor and persistence. Category targets require GOAL-11 and CAT-07. Implemented: full-screen editor (an app with search, a category, or all screen time; At least / Limit / Stay under; −/+ and presets; day chips with Every day / Weekdays / Weekends; On switch; delete), same `UsageRule.problems()` as the repository, a deleted category's draft explains itself and needs a new target before it can be turned on. JVM tests pass | P1 | M | M3 | ◐ |
| GOAL-09 | Verify independent evaluation of overlapping app, category and total rules | Explicit regression with Instagram 15/20 and Social ≥ 15/60, plus total usage and threshold boundaries. DET-05 covers UI. Implemented in `EvaluateUsageRulesUseCaseTest`: overlap (15 → 17 min Instagram), good-category minimum + app minimum + bad-category limit side by side, inclusive 80 %/100 % boundaries to the millisecond, viewing-zone day with hidden apps excluded | P1 | S | M3 | ☑ |
| GOAL-10 | Create immutable daily rule results with stable rule identity and definition/membership effective for that day | Late ingestion and edits before evaluation cannot rewrite history. Distinguish unknown days from results; cover zone change and deleted rules | P1 | L | M3 | ☐ |
| GOAL-11 | Enforce typed targets and category FK; allow a disabled category draft with no target after deletion | Enabled rule must resolve its target. Validate migrations, existing rules and atomic delete/disable via CAT-07. Implemented: schema v2 typed columns + FK, `UsageRule.problems()` enforced by the repository, drafts map to `NoTarget` and are never enabled; migration JVM-tested, device run pending the freeze | P1 | M | Before category rules | ◐ |
| GOAL-12 | Goals and limits over a week, a month or custom dates, next to daily ones (a low daily goal plus a higher weekly or monthly one for flexibility) | Implemented (schema v3, `period_type`/`period_start`/`period_end`): editor Period section (Every day / Each week / Each month / Dates with a range picker), amounts up to 24 h per day of the period, weeks follow the week setting, progress since the window's start with "about X a day for N days"; custom dates show "Starts …" / "Ended" outside the window; Today's summary and badges stay daily. JVM tests incl. v2→v3 migration | P1 | M | M3 | ◐ |
| GOAL-03 | History: days a limit was respected / goal reached, streaks (reads GOAL-10 snapshots, not recomputed) | Needs GOAL-10 | P2 | M | M3 | ☐ |
| GOAL-04 | Summary card on Today ("2 of 3 limits respected") | Implemented: card under the total on the current Day ("1 of 2 limits respected · 1 of 1 goals reached"); hidden on other periods. JVM test | P2 | S | M3 | ◐ |
| GOAL-05 | Badges on Today rows (near/over limit) | Implemented: "Near limit" (amber) / "Over limit" (red) next to opens for the app's own limits, current Day only, read by TalkBack. JVM test | P2 | S | M3 | ◐ |
| GOAL-06 | Notifications at 80 % / 100 % via 15-min WorkManager check (POST_NOTIFICATIONS) | One notification per rule per threshold per day. Implemented (phone notifications only, no blocking): `RuleCheckWorker` every 15 min refreshes usage and posts what `RuleNotificationPlanner` says is due; LIMIT rules once at 80 % and once at 100 % per window (day/week/month/dates), "Stay under" silent; goal reminders (see GOAL-08); sent keys in DataStore `notifications` (pruned after 40 days, not backed up); channels "Limits" and "Goal reminders"; Goals tab asks for the permission. Nothing is sent after a failed refresh or without usage access. JVM tests; device check pending | P1 | M | M3 | ◐ |
| GOAL-06b | Predicted-hit scheduling while a limited app is open (docs/USAGE_TRACKING.md §6) | Lag < 1 min in manual test | P2 | M | M3 | ☐ |
| GOAL-07 | Optional enforcement: foreground watcher + "time's up" overlay (SYSTEM_ALERT_WINDOW), "5 more minutes" | Decision recorded in ADR-0009 first | P3 | L | — | ☐ |
| GOAL-08 | Min-goal celebration + reminder ("15 min of Duolingo left today") in the evening | Reminder implemented with GOAL-06 (decided 2026-11-30): one per goal per day at a random time 10:30–18:30 (fixed per rule and day; a late check still sends until 19:30), "not started" vs "in progress" texts with a motivational line, weekly/monthly/date goals show the pace per remaining day. Celebration not built | P3 | S | — | ◐ |
| GOAL-13 | Goal tiles at the top of the Goals tab, in both the Screen time and Fitness tabs ([design](features/goals-tiles-design.md), recommendation D1: Goals tab only) | 2-column grid of rounded tiles: icon pill, name, big number, remaining line; background fill = progress. Goals fill toward done and turn green with a check; limits neutral < 80 %, amber at 80 %, red over ("Over by 12m"). Paused / not active today / no data = outlined, no fill, never a fill that looks like zero. Tap opens the editor. One merged TalkBack summary per tile. Pages (dots) past 6 tiles. No new data: reads `RuleProgress`. ViewModel tests + Compose previews. Implemented 2026-12-01 (`RuleTile` in core:ui, `GoalTiles` in feature:goals; hidden while not measured, the banner explains). JVM tests; device check pending | P2 | M | M3 | ◐ |
| GOAL-14 | Hero ring for the main goal (D2: the first goal in the user's order) | Large Canvas ring left of the tiles with number, target and period ("Today", "This week"); same status colors as tiles. Needs GOAL-15 for the order; until then the first goal by id. Implemented 2026-12-01 (`RuleHeroRing`): the first running rule in creation order, two tiles beside it. Device check pending | P2 | S | M3 | ◐ |
| GOAL-15 | Reorder goals and limits (drag in the list), order saved per rule | Order drives the hero ring and tile order. Additive schema change (`sort_order`) with a real migration and test, or DataStore if no migration is wanted; decide with GOAL-10. Decided 2026-12-01: DataStore (`user_prefs` key `rule_order`, rule uids; no migration). Implemented: "Change order" in the Goals top bar opens a list of the tab's rules with drag handles and TalkBack "Move up/down"; saved when a drag ends; sections, ring and tiles follow it (user order wins over GOAL-16 urgency); rules not in the order come last. JVM tests; device check pending | P2 | M | M3 | ◐ |
| GOAL-16 | Tile sorting with goals and limits mixed (D3) | Default order by urgency: over limit, near limit, goals in progress, reached, then paused/not active; a user order from GOAL-15 wins when set. The list under the tiles keeps its sections and editing (D4). Implemented 2026-12-01 (`tileOrder`, JVM-tested); the user order waits for GOAL-15 | P2 | S | M3 | ◐ |
| GOAL-17 | "Since last open" highlight on the hero ring ("+1,200") (D5: later) | Remember the last seen value per rule; show the new part as a highlighted arc segment. Only after GOAL-13/14 have been used for a while | P3 | S | — | ☐ |

## FIT: Fitness from Health Connect (core:healthconnect, feature:fitness, core:data, core:domain, core:work, feature:goals)
Spec: [features/fitness.md](features/fitness.md) · Decision: [ADR-0015](adr/0015-health-connect-fitness-source.md).
**Scope (decided 2026-11-30):** steps, plus walking/hiking and cycling (bike, e-bike, static bike) sessions, read
**only** from Health Connect (never written). Everything else is ignored for now, but the tables use a long
metric/activity layout so more data needs no schema change. Imported data is always kept and included in Android
backup. After the one-time history import, syncs catch up from the last day with data (never later than yesterday)
to now. The app gets two areas, **Screen time** and **Fitness**; Goals is split the same way.
Suggested order: FIT-01–07 (data), FIT-12 (rules), FIT-08/10/13 (UI), FIT-14 (notifications), then the rest.

| ID | Story | Acceptance criteria | Pri | Size | M | Status |
|----|-------|---------------------|-----|------|---|--------|
| FIT-01 | `core:healthconnect` adapter: availability (`getSdkStatus`), feature checks (history, background), `HealthDataSource` for hourly aggregates, sessions filtered to tracked types, per-session values and oldest record | No Health Connect type outside the module; failures mapped to NoPermission / RateLimited / Unavailable / Failed, never to zero. JVM tests with `connect-testing`. Implemented 2026-11-30 over connect-client 1.1.0 (stable); adapter not JVM-tested (connect-testing pins an alpha client), the sync above it is. Device check pending (FIT-15) | P1 | M | MF | ◐ |
| FIT-02 | Permissions: `READ_STEPS`, `READ_EXERCISE`; optional history and background reads; rationale activity and `VIEW_PERMISSION_USAGE` alias; `<queries>` for Android 12–13 | The Health Connect dialog opens on the Pixel 8 Pro; a denied permission leaves a clear state for steps or activities; privacy text says read only and on the phone. Implemented: manifest permissions, `HealthPermissionsRationaleActivity` + `ViewPermissionUsageActivity` alias, request via core:ui. Device check pending (FIT-15) | P1 | M | MF | ◐ |
| FIT-03 | Schema v4 (or next): `fitness_hourly(metric, start_ms, value)`, `activity_sessions`, `activity_session_values(session_id, metric, value)`, `usage_rules.metric` (default `SCREEN_TIME`) and `target_activity`; DAOs with viewing-zone period sums | Additive migration; `MigrationJvmTest` from v3 with populated rules; no row (no data) differs from 0; DST and 30-minute-offset tests; a new metric or activity key needs no migration. Device migration test pending the freeze. Implemented: schema v4, `MIGRATION_3_4`, `FitnessDao`; JVM migration and DAO tests pass; device migration test extended, not run (freeze). Device check pending (FIT-15) | P1 | M | MF | ◐ |
| FIT-04 | Hourly steps import with the aggregate API | Upsert by (metric, hour); never sums raw records; a repeated chunk changes nothing. Implemented in `HealthConnectSync`. Device check pending (FIT-15) | P1 | S | MF | ◐ |
| FIT-05 | Activity sessions: walking, hiking, biking, stationary biking only; paging; steps per session from its own source; groups Walking & hiking / Cycling; minutes from the union of overlapping sessions | Watch + app recording of one ride counts once and lists once ("Also recorded by …"); other exercise types never stored; e-bike rides (`BIKING`) count as cycling; pauses excluded. Implemented (`ActivityCluster`: union time x active share). Device check pending (FIT-15) | P1 | M | MF | ◐ |
| FIT-06 | Historic import: find the oldest record, import newest first in 7-day chunks back to it, cursor in DataStore `health_sync`, resumable unique worker, rate-limit backoff, progress; also runs for only the new items when the tracked set grows | Interrupt and resume without gaps or duplicates; stops at the oldest record (fallback: 12 empty chunks, hard stop 2010); without history permission stops at Health Connect's 30-day limit and says so. Implemented: `FitnessHistoryImportWorker` (unique, KEEP), resumes at the cursor; JVM-tested. Device check pending (FIT-15) | P1 | L | MF | ◐ |
| FIT-07 | Catch-up sync, hourly and on resume: from the start of the last day with data (never later than yesterday) to now; upsert only, nothing deleted | Late upload later in the last data day and a watch upload of last evening after midnight are both picked up; a five-day gap fills in one sync; Re-import in Settings reads everything again without deleting. Implemented: `FitnessSyncWorker` hourly + on resume of Fitness, Goals and Settings; JVM-tested. Device check pending (FIT-15) | P1 | M | MF | ◐ |
| FIT-08 | Fitness tab: range selector (shared `UsagePeriod`), chips Steps / Walking & hiking / Cycling, hero total, average and change, chart, fitness goals strip, activity list, sync status | All states in the spec (not installed, not connected, partial permissions, importing, no data, background off, disconnected, ready). Implemented (feature:fitness). Device check pending (FIT-15) | P1 | L | MF | ◐ |
| FIT-09 | Activity detail: type, times, active time, steps, source app, "Open in" | Manual entries marked; recorded offset shown after travel. Implemented. Device check pending (FIT-15) | P2 | S | MF | ◐ |
| FIT-10 | Two areas in the navigation, option A (decided 2026-11-30): bottom bar Screen time · Fitness · Goals · Settings, Categories inside Screen time ("Apps \| Categories"); optional Health Connect page in onboarding; "Show fitness" switch. Implemented (Today and Categories share the Screen time tab). Device check pending (FIT-15) | Tab state kept per tab; Back returns to Screen time; with fitness off nothing reads Health Connect | P1 | M | MF | ◐ |
| FIT-11 | Settings → Health Connect: status, permissions, past data and background toggles, import progress and Re-import, last sync and Retry, Show fitness, Disconnect | Disconnect revokes permissions, stops workers, keeps all imported data ("Not connected since …") and pauses fitness goals; reconnecting catches up from the last data day. Implemented. Device check pending (FIT-15) | P1 | M | MF | ◐ |
| FIT-12 | Fitness rules: `RuleMetric` (STEPS, ACTIVITY_MINUTES, ACTIVITY_SESSIONS), `RuleTarget.Fitness(metric, group)`, amount in the metric's unit, validation per metric, `EvaluateFitnessRulesUseCase`, `RuleProgress` in amounts, merged progress with a domain | 8,000 steps a day, 60,000 a week, 30 min walking or hiking a day, 3 rides a week, 10 h cycling on custom dates all evaluate; MIN_GOAL only in v1; screen-time rules unchanged (regression tests). Implemented; screen-time regression tests unchanged and passing. Device check pending (FIT-15) | P1 | M | MF | ◐ |
| FIT-13 | Goals split: top tabs Screen time / Fitness with their own summary, sections and banners; fitness editor (what, minutes or sessions, presets, shared period/days/on-off) | Add opens the visible domain's editor; a notification opens the right tab; editor validation matches the repository. Implemented. Device check pending (FIT-15) | P1 | M | MF | ◐ |
| FIT-14 | Fitness notifications: daily reminder in the same 10:30–18:30 window as screen time (decided 2026-11-30, same planner), texts for steps, walks and rides, "Goal reached" (switch), channel "Fitness reminders" | Sync before the check; nothing after a failed sync or without background access; refresh per domain so a failed one silences only its own notifications. Implemented ("Fitness reminders" channel). Device check pending (FIT-15) | P1 | M | MF | ◐ |
| FIT-15 | Verify on the Pixel 8 Pro: a week of daily steps and walks/rides against the Fit and watch apps; full-history import time; reminder after a late watch upload | Differences explained in TESTING.md | P1 | S | MF | ☐ |
| FIT-16 | Export and import of fitness data (next export format version) | With the DATA epic; re-import from Health Connect and Android backup stay the main recovery paths | P3 | M | M4 | ☐ |
| FIT-17 | More data: distance, calories, floors, heart rate, sleep, more activity types (running…) | Each needs its permission and a product decision; added through `TrackedFitnessData` with a one-time import, no schema change | P3 | M | — | ☐ |
| FIT-18 | Overview home with today's screen time and fitness side by side | After both areas are in use | P3 | M | — | ☐ |
| FIT-19 | Hide an imported session in the app (for one deleted or wrong in Health Connect) | Hidden sessions leave totals and goals; imported rows are still never deleted | P3 | S | — | ☐ |

## CUS: Custom goals (feature:goals, core:model, core:database, core:data, core:domain, core:work)
Design and plan: [features/custom-goals.md](features/custom-goals.md) (proposed 2026-12-01, decisions D1–D10 open).
Goals the user defines and logs by hand: done/not done ("take vitamin D every day") or an amount ("8 glasses of
water", "1 of 100 books"), once or recurring. They are rules in a third area `TrackingDomain.CUSTOM` with manual
entries, so the tiles, ring, order, statuses and reminders are reused. Suggested order: CUS-01–04 (data), CUS-05–07
(UI), CUS-08–10, CUS-13, then the rest. CUS-01–10 implemented 2026-12-01 and JVM-tested (◐): the instrumented `MigrationTest` 4→5 and the device week (CUS-13) wait for the TRK-09 freeze to end.

| ID | Story | Acceptance criteria | Pri | Size | M | Status |
|----|-------|---------------------|-----|------|---|--------|
| CUS-01 | Model: `TrackingDomain.CUSTOM`, `RuleTarget.Custom` (kind CHECK/AMOUNT, unit, step, icon), `RuleMetric.CUSTOM_COUNT`, `RulePeriod.Once(start, due?)`, `RuleStatus.OVERDUE` | Name required (1–60 chars); whole amounts 1–10,000 per day of the period; `Once` without due date has no one-year cap; only MIN_GOAL and MAX_GOAL (D6); every exhaustive `when` over domain and status handles the new values; texts show the unit ("5 of 8 glasses") | P2 | M | MC | ◐ |
| CUS-02 | Schema v5: `usage_rules` custom columns (kind, unit, step, icon, reminder_minute, archived_at) and period type ONCE; new table `goal_entries` (uid, rule_uid, day, logged_at, amount, note) | Additive `MIGRATION_4_5`, no data loss, schema JSON exported; JVM migration test now, instrumented `MigrationTest` 4→5 written and run after the TRK-09 freeze | P2 | M | MC | ◐ |
| CUS-03 | `GoalEntryRepository`: log, undo last, set a day's total, delete an entry, totals per window, entries per goal; rules: archive/restore, delete with entries in one transaction | Entries count for a local day (backdating allowed, not in the future); amounts > 0; test double in `core:testing` | P2 | M | MC | ◐ |
| CUS-04 | `EvaluateCustomGoalsUseCase` and `LogCustomGoalUseCase`; `ObserveRuleProgressUseCase` combines screen time, fitness and custom | Same windows, weekdays and statuses as other rules; a logged zero is real data; a one-off past its due day is OVERDUE; a reached one-off stays reached; OVERDUE sorts first in `tileOrder` | P2 | M | MC | ◐ |
| CUS-05 | Editor for custom goals: name, emoji (D9), kind, unit and step, at least / stay under, schedule (Once with optional due date, every day with weekdays, week, month, dates), reminder (D3), on/off, archive, delete (D8) | Validation matches the repository; Add on the Personal tab opens this editor; the delete confirmation names the number of entries | P2 | M | MC | ◐ |
| CUS-06 | Goals tab "Personal" (D1) with summary, ring, tiles and list (sections Today / One-off / Completed); quick button ✓ or "+step" on tiles, ring and rows (D2) | Personal tab always shown (so the first goal can be added), even with fitness off; quick button has its own 48 dp target and a TalkBack label; snackbar undo; reorder works per tab | P2 | M | MC | ◐ |
| CUS-07 | Log sheet: − / + / set amount / log for yesterday, today's entries with delete, Edit link | `−` removes the last entry of the window; a tap on a custom tile or row opens the sheet, not the editor (D2) | P2 | M | MC | ◐ |
| CUS-08 | Reminders for custom goals: optional time per goal, else the shared 10:30–18:30 window (D3); one-off reminders the day before, on and after the due day; channel "Personal reminders"; tap opens the Personal tab | Planner unit tests: set time, late check until +1 h, nothing once reached, nothing for stay under, due-day texts | P2 | M | MC | ◐ |
| CUS-09 | Notification action "Done" / "+1 glass" (D4) that logs without opening the app and updates the notification | Receiver uses `LogCustomGoalUseCase`; double taps log once; works after a reboot and from the lock screen | P2 | S | MC | ◐ |
| CUS-10 | One-off life cycle (D5): Completed section with "Do again", Overdue until done/moved/archived; Archived list behind ⋮ with restore | Archived goals leave tiles, summary and reminders and keep their entries | P2 | S | MC | ◐ |
| CUS-11 | Streaks and history (D10): current and best streak per recurring goal, week strip and month calendar on the log sheet | Streak counts windows reached in a row; paused days and inactive weekdays don't break it | P3 | M | — | ☐ |
| CUS-12 | Export and import of custom goals and `goal_entries` (next export format version) | With the DATA epic; entries referenced by rule uid; round-trip test | P3 | M | M4 | ☐ |
| CUS-13 | Verify on the Pixel 8 Pro for a week: create, log, undo, reminders with and without a time, notification action, one-off due and overdue, archive | Results in TESTING.md | P2 | S | MC | ☐ |
| CUS-14 | Home-screen widget (Glance) or Quick Settings tile for one-tap logging | After CUS-09; reuses `LogCustomGoalUseCase` | P3 | M | — | ☐ |
| CUS-15 | ADR-0016 "Custom goals are rules with manual entries" after the decisions | Records the rejected separate habit feature and the day-based entries | P2 | S | MC | ☑ |

## SET: Settings (feature:settings, core:datastore)
| ID | Story | Pri | Size | M | Status |
|----|-------|-----|------|---|--------|
| SET-01 | Settings screen: usage access status, theme, dynamic color, version | P1 | S | M1 | ☑ |
| SET-02 | Replace ignored Settings tests. Inject a version provider; test initial state, permission/freshness, theme and week policy persistence. Implemented: `AppVersionProvider` (core:common), ignored stubs replaced by 5 JVM tests, all pass, 0 skipped (bundled pass 2026-11-30) | P2 | M | M1 | ☑ |
| SET-03 | Add open-source licenses and a privacy statement to About before distribution. Align with SET-03a and the verified release configuration. Settings › Privacy & about has the statement, a health note, version and AboutLibraries licenses (PROD-10). 2026-12-06: privacy-policy link (`site/privacy.html` on GitHub Pages, PROD-04) and "Send feedback" (placeholder address until PROD-11) added there, in onboarding and on the Health Connect rationale screen; Pages not published yet, device check pending | P1 | S | M5 | ◐ |
| SET-03a | Align onboarding and Settings privacy copy with DATA-17 before pilot. Explain on-device processing and Android-managed backup and transfer. Copy updated in onboarding, Settings, manifest comment and Fastlane listing; build and on-device check pending | P1 | S | M1 | ◐ |
| SET-04 | Manage hidden apps and restore visibility, including user-hidden and default-hidden system packages. Cover Key Chain in a manual fixture. Implemented: Settings → Hidden apps (count) → screen with Hidden by you / Hidden by default / Shown by you, Show / Hide again, snackbar Undo, package name and "Not installed" shown. JVM tests pass (bundled pass 2026-11-30); Key Chain check on device pending | P1 | M | M1 | ◐ |
| SET-05 | Configurable day cutoff. Define historical, range, goal, backup and DNT day-boundary behavior before estimating implementation | P3 | L | — | ☐ |

## DATA: Portability, backup & import (feature:portability, core:portability, core:work)
Spec: [features/portability.md](features/portability.md) · File format: [EXPORT_FORMAT.md](EXPORT_FORMAT.md) ·
Decision: [ADR-0012](adr/0012-data-portability.md). The app stays offline (no INTERNET permission): files go to a
location the user picks, and any cloud sync is done by the user's storage provider or sync app.
Room stays the live database; files are copies. **Order:** manual export + restore first (phase A: DATA-04/05/06,
DATA-01, DATA-08, DATA-09a, DATA-14, DATA-18), automation after (phase B: DATA-07, DATA-15, DATA-09/10, DATA-13). DATA-03 starts with the current OS path in M1. DATA-16 is required before promising category/rule restoration when those records exist.

**Foundation**
| ID | Item | Acceptance criteria | Pri | Size | M | Status |
|----|------|---------------------|-----|------|---|--------|
| DATA-04 | Export format v1: finalize [EXPORT_FORMAT.md](EXPORT_FORMAT.md), add JSON Schemas + sample export under `docs/schemas/` | A web/desktop developer can parse a sample export with only the docs | P1 | S | M4 | ☐ |
| DATA-05 | `core:portability` module: pure-Kotlin writer/reader for v1 (manifest, apps, categories, rules, monthly session CSVs, zip), SHA-256 per file | Round-trip test (write → read → equal); golden-file test against `docs/schemas` sample; reader ignores unknown fields/columns | P1 | M | M4 | ☐ |
| DATA-06 | Add recording-source provenance, stable category/rule UIDs and device labels. Define legacy v1 ownership on active installations versus restored copies before migration | Populated migration with INFRA-14, stable IDs on retry, and replacement limited to owned and sufficiently covered local rows. Unknown provenance stays protected under TRK-14 | P1 | L | First schema change planning / M4 | ☐ |

**Export & backup**
| ID | Item | Acceptance criteria | Pri | Size | M | Status |
|----|------|---------------------|-----|------|---|--------|
| DATA-01 | **Export backup**: full history (sessions, app assignments, categories, rules) as a `.zip` archive (format v1) via the system file picker "Save as" (local folder such as Downloads/Documents that survives uninstall, SD card, Drive, any provider) | No permission needed; progress + result shown; works offline; 5 years of typical data exports in < 10 s on the Pixel 9 | P1 | M | M4 | ☐ |
| DATA-07 | Mirror folder: user picks a folder once (SAF document tree, persisted permission); after each ingestion, write only the changed month files + metadata, manifest last | Normal refresh rewrites only changed months; DNT conversion can invalidate older months. Verify hashes, provider capabilities and manifest-last publication; reject incomplete snapshots | P2 | L | M4 | ☐ |
| DATA-14 | "Data & backup" screen (from Settings): **Export backup** and **Import backup** first; later mirror folder status (folder, last write, errors), device label | Mirror errors (folder deleted, permission revoked) shown with a "choose folder again" action | P1 | M | M4 | ☐ |
| DATA-17 | **Decided 2026-11-30: keep the OS-managed copy** (option A). `data_extraction_rules.xml` keeps the database + preferences in both Google cloud backup and device transfer, as the safety net until manual export exists. Revisit once DATA-07 (backup folder) runs: option B = drop `database` from `<cloud-backup>`, keep `<device-transfer>` | Recorded in ADR-0012; no change needed now | P1 | S | M4 | ☑ |
| DATA-15 | Scheduled archive backups: weekly `.zip` into the mirror folder, keep the last N (default 4) | Runs in the ingestion worker chain; old archives pruned. Interim done 2026-12-06: weekly database copy (`taskmonium-auto-<date>.db`) to a chosen folder, newest 4 kept, daily `AutoBackupWorker` check; `.zip` archive waits for the export format | P2 | S | M4 | ◐ |
| DATA-13 | Cloud backup guide + verification: Google Drive (one-shot export), a synced local folder (e.g. Syncthing, FolderSync, Autosync), providers that support folder trees (Nextcloud, Dropbox...) | `docs/BACKUP.md` table of what works on the Pixel 9, tested | P2 | S | M4 | ☐ |
| DATA-03 | Exercise current Android cloud backup and device transfer separately (DATA-17). Re-run after provenance changes | Record populated v1 restore, absent checkpoint, first nonempty refresh, retention of recent/old history and access re-grant on safe test installations | P1 | M | M1 | ☐ |
| DATA-11 | Raw SQLite snapshot (`VACUUM INTO`) for an exact same-app restore | Restorable by DATA-08 | P3 | S | — | ☐ |
| DATA-12 | Optional encryption of archives/mirror (password, AES-256-GCM, key from Argon2id/PBKDF2) | Format v1 `encryption` block in manifest; wrong password → clear error | P3 | M | — | ☐ |

**Import & multiple devices**
| ID | Item | Acceptance criteria | Pri | Size | M | Status |
|----|------|---------------------|-----|------|---|--------|
| DATA-08 | Validate and stage a complete archive before any live writes. Preview scope/conflicts, apply atomically and serialize with ingestion | Reject corrupt, oversized and unsupported input. Repeat import, older archive, partial overlap, cancellation/failure and first refresh leave correct counts. Newer source export may replace only declared covered rows | P1 | L | M4 | ☐ |
| DATA-09 | Optional Phase B device aliases and device timeline management, extending Phase A same-phone recovery | Undo links; distinguish concurrent distinct devices from reinstall duplicates; preserve non-overlapping history | P2 | M | M4 | ☐ |
| DATA-09a | Minimum same-phone reconciliation for reinstall and debug → release in Phase A | Explicit restore intent plus source and coverage policy. Duplicate sessions count once and partial local days do not hide valid older usage. Blocks DATA-18 | P1 | L | M4 | ☐ |
| DATA-18 | Verify manual restore on reference/disposable installations: reinstall, repeated import, refresh and second-phone restore | Record before/after counts and totals, partial overlap, non-overlapping history and active permissions in docs/BACKUP.md | P1 | M | M4 | ☐ |
| DATA-10 | Device filter in Today / App detail / trends: This phone · All devices · per device | Default "This phone"; filter persisted | P2 | M | M4 | ☐ |
| DATA-16 | Restore category assignments and rules when the archive contains them (Phase A if available). Match stable IDs; report conflicts and preserve local edits | Preview, preserve valid bindings and report each item added/skipped. Test legacy fallback only if explicitly defined | P1 | M | M4 | ☐ |

**Retention**
| ID | Item | Pri | Size | M | Status |
|----|------|-----|------|---|--------|
| DATA-02 | Retention setting (keep forever / 1 year / 90 days) + cleanup in worker; never deletes data not yet mirrored/exported if a mirror is configured | P3 | S | — | ☐ |

## REL: Release & distribution
| ID | Item | Pri | Size | M | Status |
|----|------|-----|------|---|--------|
| REL-00 | Document USB and wireless debug installation (`installDebug`); validated debug APK installation on Pixel 8 Pro. Pixel 9 accuracy evidence remains in TRK-09 | P1 | S | M1 | ☑ |
| REL-01 | Play developer account; create app; Play App Signing | P2 | S | M5 | ☐ |
| REL-02 | Upload keystore; base64 + passwords as GitHub Environment secrets; offline backup | P2 | S | M5 | ☐ |
| REL-03 | First manual upload to internal track | P2 | S | M5 | ☐ |
| REL-04 | Play service account + Fastlane `internal` lane from CI | P2 | M | M5 | ☐ |
| REL-05 | Verify the merged release manifest, Usage access declaration and Data Safety answers against the actual app and backup paths. Answers drafted in [PLAY_DECLARATIONS.md](PLAY_DECLARATIONS.md) (PROD-07); verification on the release build pending | P1 | M | M5 | ◐ |
| REL-06 | Store listing + screenshots (only for a public launch) | P3 | M | — | ☐ |
| REL-07 | Privacy policy page (required by Play for sensitive permissions even without data collection) | P1 | S | M5 | ☐ |
| REL-08 | Verify a signed release-like install and history recovery on a disposable reference installation before wider distribution | P1 | M | M5 | ☐ |
| REL-09 | Yearly, before 31 August: raise `targetSdk` to the level Play requires (usually the newest API), review that release's behaviour changes, run the JVM and device suites, update this item's next date (PROD-02, ADR-0011). Next: by 2027-08-31 (today 37, above the 36 required since 2026-08-31) | P1 | S | — | ☐ |
| REL-10 | Release pipeline: commit `Gemfile.lock` after the first `bundle install` (owner decision 3A, 2026-12-06: deferred until the Play uploads, REL-04, are set up; no Ruby on the dev PC yet), keep `CHANGELOG.md` and copy each version's notes to `fastlane/.../changelogs/<versionCode>.txt`, require a green CI run on the tagged commit (PROD-14; actions already pinned by SEC-06). `CHANGELOG.md` added 2026-12-06 | P2 | S | M5 | ◐ |

## Phase 2 epics (post-1.0, each = new module or additive change)
| Epic | Summary | New module(s) |
|------|---------|---------------|
| WID | Home-screen widget: today's total + top 3 apps (Glance) | `feature:widget` |
| WEEK | Weekly report notification every Monday ("-12 % vs last week") | `core:work` |
| FOCUS | Focus sessions / bedtime mode: limits for all apps in a time window | `feature:focus` |
| NOTIF | Notification counts per app (NotificationListenerService) | `core:notifications` |
| WEAR | Wear OS tile with today's screen time | `wear` app module |
| WEB | Web platform: browser-based viewer/dashboard that opens export archives or mirror folders **locally** (no upload; File System Access API, DuckDB-WASM or plain CSV parsing), multi-device merge | separate `web/` project, contract = [EXPORT_FORMAT.md](EXPORT_FORMAT.md) |
| SYNC | Automatic multi-device sync via a backend (only if file-based import/mirror proves insufficient; would need INTERNET, see ADR-0004/0012) | `core:backend` |
| ACCT | Google sign-in, **only together with a hosted feature** (SYNC or WEB with server storage). Tracking, goals and file restore stay usable offline without an account. Spec: [features/account.md](features/account.md) | `core:auth`, backend |

### ACCT backlog (Phase 2, only when SYNC/hosted WEB starts)
| ID | Item | Acceptance criteria | Pri | Size |
|----|------|---------------------|-----|------|
| ACCT-01 | Sign in with Google via **Android Credential Manager** (Google ID option, button flow as fallback), optional and never required for local features | Sign-out keeps all local data; app fully usable signed out | P2 | M |
| ACCT-02 | Backend verifies the **Google ID token** on its side (signature, `aud` = our web client id, `iss`, `exp`) and never trusts client-sent user ids | Verification unit tests with invalid/expired/foreign-audience tokens | P1 | M |
| ACCT-03 | Link to an internal account using Google's stable **`sub`** claim (never email as key); store email only as display info | Changing the Google email keeps the same account | P1 | S |
| ACCT-04 | **Authorization on every request:** each record carries an account id; every read/write is checked against the authenticated account (rules or middleware), with tests | A user can't read/write another account's records (negative tests) | P1 | M |
| ACCT-05 | Account deletion (in-app + web), deletes server data; required by Play for apps with accounts | — | P1 | M |
| ACCT-06 | If ever wanted: direct Google Drive backup needs **separate authorization** (Drive scope via the Authorization API), not implied by sign-in | Documented consent screen; still optional | P3 | M |
| KMP | Share model/domain with other platforms | `core:model`, `core:domain` → KMP |
