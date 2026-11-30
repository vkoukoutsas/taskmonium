# Backlog

**Conventions**
- IDs are `<EPIC>-<n>` and are referenced in code as `TODO("ID")` / `TODO(ID)`. Find the code for an item:
  `git grep -n "GOAL-06"`.
- **Priority:** P1 = must-have for 1.0, P2 = should-have, P3 = later.
- **Size:** S (≤ ½ day), M (1–2 days), L (3–5 days), XL (> 1 week).
- **Milestone:** see [PLAN.md](PLAN.md).
- Promote an item to a GitHub Issue (template: `.github/ISSUE_TEMPLATE/feature.md`) when you start it.

Status: ☐ todo · ◐ in progress · ☑ done (code + tests in the repo; "done" for M1 items still needs the on-device check TRK-09)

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
| INFRA-04 | GitHub repo (private), branch protection, required CI check. Done: local git repo on `main` with history. Open: create the private GitHub repo + push, branch protection, CI as a required check | P1 | S | M1 | ◐ |
| INFRA-05 | Gradle check: fail if `feature:*` depends on another feature or on `core:database/usagestats` | P2 | M | M2 | ☐ |
| INFRA-06 | Instrumented tests in CI on the `pixel9Api37` managed device; real `AppNavigationTest` journey | P2 | M | M2 | ◐ |
| INFRA-07 | Compose compiler metrics/reports behind a flag | P3 | S | — | ☐ |
| INFRA-08 | Kover coverage report + gate (≥ 80 % on `core:data/ingest`, `core:domain`) | P2 | S | M2 | ☐ |
| INFRA-09 | Baseline Profile + Macrobenchmark (startup, Today scroll) | P3 | L | M5 | ☐ |
| INFRA-10 | StrictMode in debug builds | P2 | S | M5 | ☐ |
| INFRA-11 | Logging (Timber) behind an interface; no crash SDK (no INTERNET permission, see ADR-0004) | P2 | S | M5 | ☐ |
| INFRA-13 | Compose screenshot tests (Roborazzi) for designsystem/core:ui | P3 | M | — | ☐ |
| INFRA-14 | CI check: schema JSON committed & `MigrationTest` covers every version | P2 | S | M2 | ☐ |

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
| TRK-09 | Accuracy runbook: 7 days vs Digital Wellbeing on the Pixel 9; mismatches become sessionizer tests | P1 | S | M1 | ☐ |
| TRK-10 | ~~Week / month trends~~ → superseded by the RANGE epic (rolling and calendar periods) | — | — | — | ➜ RANGE |
| TRK-11 | Known-limitations follow-ups: PiP, time-zone travel, very long stale "resumed" (cap?) | P3 | M | — | ☐ |
| TRK-12 | ~~Hourly distribution of the day~~ → part of RANGE-03 (hourly chart for 24 h / 48 h / day) | — | — | — | ➜ RANGE |

## UI: App shell & navigation
| ID | Item | Pri | Size | M | Status |
|----|------|-----|------|---|--------|
| UI-01 | Adaptive scaffold (bottom bar / rail), 4 tabs, per-tab state, bar hidden on onboarding/detail | P1 | M | M1 | ☑ |
| UI-02 | Splash kept until start destination known; onboarding vs Today | P1 | S | M1 | ☑ |
| UI-03 | App-wide snackbar host (e.g. "Usage access was turned off") | P2 | S | M5 | ☐ |
| A11Y-01 | Accessibility pass: content descriptions, chart summaries, touch targets, TalkBack, font scaling | P1 | M | M5 | ◐ |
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
| TODAY-03 | 7-day mini chart with the selected day highlighted | Zero-filled days; TalkBack summary | P1 | S | M1 | ☑ |
| TODAY-04 | ~~Date picker~~ → RANGE-07 (period picker: any day, week, month, year) | — | — | — | — | ➜ RANGE |
| TODAY-05 | Category breakdown on Today (needs CAT) | — | P2 | S | M2 | ☐ |

## DET: App detail (feature:appdetail)
| ID | Story | Acceptance criteria | Pri | Size | M | Status |
|----|-------|---------------------|-----|------|---|--------|
| DET-01 | For one app: day total, opens, longest session, 7-day chart + average, sessions list | Uninstalled apps still shown from cache | P1 | M | M1 | ☑ |
| DET-02 | Hide/unhide an app from totals | Immediate effect on Today | P1 | S | M1 | ☑ |
| DET-03 | Set category from detail (needs CAT-03) | — | P2 | S | M2 | ☐ |
| DET-04 | Set goal/limit from detail (needs GOAL-02) | — | P2 | S | M3 | ☐ |
| DET-05 | Show **every rule that applies** to the app on App detail: its own rule, its category's rule, total screen time, each with progress | With Social 60 min + Instagram 20 min, Instagram's detail shows both, and which threshold is nearest | P1 | S | M3 | ☐ |

## RANGE: Time ranges & periods (feature:today, feature:appdetail, core:data, core:domain)
Spec: [features/time-ranges.md](features/time-ranges.md). Two kinds of range:
**rolling** (ending *now*: last 24 h, last 48 h), **last 7 days** (today + the 6 previous calendar days) and
**calendar** (a day, an ISO week such as
"Week 1, 2026", a month such as "September 2026", a year such as "2026"), each with previous/next navigation.

| ID | Story | Acceptance criteria | Pri | Size | M | Status |
|----|-------|---------------------|-----|------|---|--------|
| RANGE-01 | Domain model `UsagePeriod` (Day, Rolling(24h/48h), Last7Days (calendar: today + 6 previous days), Week, Month, Year) → `[from, to)` instants in the current zone, labels, previous/next, chart bucket size | Unit tests incl. DST days (23/25 h), ISO week 53, leap years, week 1 starting in the previous December | P1 | S | M2 | ☑ |
| RANGE-02 | Range queries on sessions: totals per app / per bucket for any `[from, to)`, **clipping** sessions that cross the range edges (`MIN(end, to) - MAX(start, from)`) | Rolling 24 h at 15:00 counts yesterday 15:00→now exactly; DAO tests | P1 | M | M2 | ☑ |
| RANGE-03 | Charts per period: 24 h / 48 h / Day → **hourly** bars; 7 d / Week → 7 daily bars; Month → one bar per day; Year → 12 monthly bars | Selected/current bucket highlighted; TalkBack summary per chart | P1 | M | M2 | ☑ |
| RANGE-04 | Range selector on the usage screen (Today tab): `24h · 48h · 7d · Day · Week · Month · Year`, default **Day** | Selection persisted (SavedStateHandle + DataStore for the default); app list re-sorts for the range | P1 | M | M2 | ☑ |
| RANGE-05 | Calendar navigation: ◀ ▶ moves by one period ("Week 47, 2026" → "Week 48, 2026"); "Now" chip returns to the current period; never into the future, never before the first recorded day | Bounds tested | P1 | S | M2 | ☑ |
| RANGE-06 | Period stats: total, **daily average** (over days that have data and have elapsed, so the current month counts days so far), opens, top apps, change vs the previous equivalent period (e.g. "-12 % vs last week") | Partial periods labelled "so far"; days before tracking started excluded from averages | P1 | M | M2 | ☑ |
| RANGE-07 | Period picker: tap the title → choose any day, week (number + date span), month or year with data | Replaces TODAY-04 | P2 | S | M2 | ☑ |
| RANGE-08 | Same range selector on **App detail** (history of one app per period) | Shares state with the usage screen when opened from it | P1 | S | M2 | ☑ |
| RANGE-09 | Week settings: weeks start Monday with **ISO 8601** numbering by default; option "follow my locale" (e.g. Sunday start, US numbering) | Setting changes labels and boundaries; documented | P2 | S | M2 | ☑ |
| RANGE-10 | Ranges in Categories (per-category totals per period) and Goals (per-day results over a period) | After CAT-01 / GOAL-10 | P2 | S | M3 | ☐ |

## DNT: Do-not-track apps (core:data, core:database, feature:appdetail, feature:settings)
Spec: [features/do-not-track.md](features/do-not-track.md) · Decision: [ADR-0014](adr/0014-do-not-track.md).
Different from **Hide** (DET-02), which keeps full detail and only leaves the app out of lists and totals.
**Do not track** keeps **only one number per app per day** (total foreground time): no sessions, opens, times of
day, label, category or rules. Detailed history is erased. In the UI all not-tracked apps appear as a single
**Other** row, which can be opened to check whether one of them took too much time on a given day.

| ID | Story | Acceptance criteria | Pri | Size | M | Status |
|----|-------|---------------------|-----|------|---|--------|
| DNT-01 | Data model: `untracked_apps(package_name PK, since_ms)` + `untracked_daily_totals(package_name, day_epoch, foreground_ms, PK(package_name, day_epoch))` | Migration + MigrationTest (bundle with the next schema change) | P1 | S | M2 | ☐ |
| DNT-02 | Ingestion: sessions of untracked packages are **summed per day in memory** and only the daily totals are written (replace days ≥ fromDay, same idempotent rule as sessions). No session rows, no `apps` metadata row | Ingestor test: untracked package in the event log → only `untracked_daily_totals` rows; re-running gives identical totals | P1 | S | M2 | ☐ |
| DNT-03 | "Don't track this app" on App detail (and long-press on a usage row) with a confirm dialog: what is kept (daily totals), what's erased (sessions, opens, times of day, category assignment, goals and limits targeting it), no undo, what's outside the app's reach (exports, Android's cloud backup until its next run). Secondary choice: **"Erase everything"** (totals too) | Explicit destructive confirm; default = keep daily totals | P1 | S | M2 | ☐ |
| DNT-04 | **Convert in one transaction:** sum the app's existing sessions per day into `untracked_daily_totals` (skipped for "Erase everything"), then delete its sessions, `apps` row (label, category, hidden flag) and rules targeting it, then insert into `untracked_apps` | Afterwards the package appears only in `untracked_apps` + `untracked_daily_totals`; per-day totals equal the previous session sums; failure rolls back everything | P1 | S | M2 | ☐ |
| DNT-05 | Physical erasure: `PRAGMA secure_delete = ON` (deleted content is overwritten, not just unlinked) + WAL checkpoint after a conversion | Erased sessions/labels not found in the `.db`/`-wal` files (byte search on a pulled DB) | P2 | S | M2 | ☐ |
| DNT-06 | Settings → **Not tracked apps** list: icon + name (resolved live from PackageManager, not stored), "Track again", "Erase totals" per app | Works for uninstalled apps (shows the package name) | P1 | S | M2 | ☐ |
| DNT-07 | **Track again:** remove from `untracked_apps`; keep its daily totals for past days (shown as day totals without detail); backfill sessions from whatever the OS still has (about a week) for that package only | Erased detail doesn't come back; no day counted twice (totals rows for backfilled days are dropped) | P2 | S | M2 | ☐ |
| DNT-08 | **Other row:** usage list shows one row "Other · N not-tracked apps · 1h 12m" (last, generic icon); tap → per-app daily totals for the selected range (labels resolved live), with a per-day chart for one app | Total screen time and total-time limits **include** Other; app/category rules and categories don't see untracked apps; Other isn't drillable to sessions | P1 | M | M2 | ☐ |
| DNT-10 | Ranges: Other is exact for Day / 7 d / Week / Month / Year; in 24 h / 48 h rolling views it shows the totals of the calendar days touched, marked "≈ whole days", and isn't in the hourly chart | Labelled in the UI; documented in time-ranges.md | P2 | S | M2 | ☐ |
| DNT-09 | Portability: exports contain no sessions or metadata of untracked apps, only their daily totals (`untracked_daily.csv`) + the list (`untracked.json`), both opt-out; import adds totals and drops sessions of locally untracked packages; after a conversion the mirror rewrites every month file that contained the package | Covered by DATA-05/07/08 tests | P1 | S | M4 | ☐ |

## CAT: Categories (feature:categories, CategoryRepository, GetCategoryUsageUseCase)
| ID | Story | Acceptance criteria | Pri | Size | M | Status |
|----|-------|---------------------|-----|------|---|--------|
| CAT-00 | Data model: `categories` table, `apps.category_id` FK (SET NULL), repository, grouping use case + test | — | P1 | S | M1 | ☑ |
| CAT-01 | Categories tab: each category's usage total for the selected day, tap → drill down to its apps | **Uncategorized** is a real group (last, also drillable); one category per app (matches the schema; totals add up to the day total) | P1 | M | M2 | ☐ |
| CAT-02 | Default categories seeded from `ApplicationInfo.category` on first run (implements the `TODO("CAT-02")` in `CategoryRepository.seedDefaultsIfEmpty`) | Social, Entertainment (video+audio), Games, Productivity, News, Navigation, Photos; undeclared apps stay Uncategorized; runs once, never overwrites user assignments | P1 | S | M2 | ☐ |
| CAT-03 | Assign apps to a category: **bulk** multi-select from the category screen, single app from App detail (DET-03) | Re-assignment reflected everywhere immediately | P1 | M | M2 | ☐ |
| CAT-04 | Category breakdown chart (Today + Categories) | — | P2 | M | M2 | ☐ |
| CAT-05 | Create / rename / recolor / reorder / delete categories | Deleting → apps Uncategorized (FK SET NULL); rules handled by CAT-07 | P1 | M | M2 | ☐ |
| CAT-06 | **History semantics v1:** category totals for past days use the app's *current* category (the query joins sessions to today's assignment); make that explicit in the UI | Info text on Categories ("Totals use current categories, also for past days"); decision recorded in ADR-0013 | P1 | S | M2 | ☐ |
| CAT-07 | Deleting a category shows the rules that target it and removes or disables them **in the same transaction** | Confirm dialog lists affected rules (delete / disable choice, **default: Disable**); no orphan rule can remain (see GOAL-11) | P1 | S | M2 | ☐ |
| CAT-08 | (Option, decided in ADR-0013) category assignment history (`app_category_history` with effective-from day) so past days keep their original category | Only if snapshots (GOAL-10) prove insufficient | P3 | M | — | ☐ |

## GOAL: Goals & limits (feature:goals, UsageRuleRepository, EvaluateUsageRulesUseCase, core:work)
| ID | Story | Acceptance criteria | Pri | Size | M | Status |
|----|-------|---------------------|-----|------|---|--------|
| GOAL-00 | Data model + evaluation (LIMIT / MAX_GOAL / MIN_GOAL; app / category / total; weekdays) + tests | 80 % warning | P1 | S | M1 | ☑ |
| GOAL-01 | Goals tab replaces the placeholder: daily progress view of all rules (progress bar, status color, "25m of 30m") | Reuses `EvaluateUsageRulesUseCase` (min goal / max goal / limit, active weekdays); **progress and warnings only**, blocking is GOAL-07 | P1 | M | M3 | ☐ |
| GOAL-02 | Rule editor: create/edit/delete a rule (target app / category / total, type, minutes, active days) | Validation: 1–1440 min | P1 | M | M3 | ☐ |
| GOAL-09 | **Overlapping rules apply together:** app, category and total rules are evaluated independently, so the same minutes count toward each | Test: Social limit 60 + Instagram limit 20, 15 min Instagram → Instagram 75 % (on track), Social ≥ 15 min; both visible (DET-05) | P1 | S | M3 | ☐ |
| GOAL-10 | **Daily rule result snapshots** (`rule_day_results`: rule uid, day, used, limit, type, status), written at end of day / next ingestion; prerequisite for GOAL-03 | Editing a rule or recategorizing an app never rewrites past results | P1 | M | M3 | ☐ |
| GOAL-11 | Rule target integrity (next schema version; bundle with GOAL-10 and, if pulled forward, DATA-06 into one migration): replace text `target_value` by typed columns (`target_package`, `target_category_id` FK → categories) | No rule can point to a deleted category; deletion behaviour per CAT-07; MigrationTest | P1 | S | M3 | ☐ |
| GOAL-03 | History: days a limit was respected / goal reached, streaks (reads GOAL-10 snapshots, not recomputed) | Needs GOAL-10 | P2 | M | M3 | ☐ |
| GOAL-04 | Summary card on Today ("2 of 3 limits respected") | — | P2 | S | M3 | ☐ |
| GOAL-05 | Badges on Today rows (near/over limit) | — | P2 | S | M3 | ☐ |
| GOAL-06 | Notifications at 80 % / 100 % via 15-min WorkManager check (POST_NOTIFICATIONS) | One notification per rule per threshold per day | P1 | M | M3 | ☐ |
| GOAL-06b | Predicted-hit scheduling while a limited app is open (docs/USAGE_TRACKING.md §6) | Lag < 1 min in manual test | P2 | M | M3 | ☐ |
| GOAL-07 | Optional enforcement: foreground watcher + "time's up" overlay (SYSTEM_ALERT_WINDOW), "5 more minutes" | Decision recorded in ADR-0009 first | P3 | L | — | ☐ |
| GOAL-08 | Min-goal celebration + reminder ("15 min of Duolingo left today") in the evening | — | P3 | S | — | ☐ |

## SET: Settings (feature:settings, core:datastore)
| ID | Story | Pri | Size | M | Status |
|----|-------|-----|------|---|--------|
| SET-01 | Settings screen: usage access status, theme, dynamic color, version | P1 | S | M1 | ☑ |
| SET-02 | Settings ViewModel tests (move versionName lookup behind an interface) | P2 | S | M2 | ☐ |
| SET-03 | About: open-source licenses, privacy statement | P1 | S | M5 | ☐ |
| SET-04 | Hidden apps list (unhide launchers/system components or user-hidden apps) | P2 | S | M2 | ☐ |
| SET-05 | "Day starts at" (e.g. 04:00) for late nights | P3 | M | — | ☐ |

## DATA: Portability, backup & import (feature:portability, core:portability, core:work)
Spec: [features/portability.md](features/portability.md) · File format: [EXPORT_FORMAT.md](EXPORT_FORMAT.md) ·
Decision: [ADR-0012](adr/0012-data-portability.md). The app stays offline (no INTERNET permission): files go to a
location the user picks, and any cloud sync is done by the user's storage provider or sync app.
Room stays the live database; files are copies. **Order:** manual export + restore first (phase A: DATA-04/05/06,
DATA-01, DATA-08, DATA-14, DATA-18, DATA-03), automation after (phase B: DATA-07, DATA-15, DATA-09/10/16, DATA-13).

**Foundation**
| ID | Item | Acceptance criteria | Pri | Size | M | Status |
|----|------|---------------------|-----|------|---|--------|
| DATA-04 | Export format v1: finalize [EXPORT_FORMAT.md](EXPORT_FORMAT.md), add JSON Schemas + sample export under `docs/schemas/` | A web/desktop developer can parse a sample export with only the docs | P1 | S | M4 | ☐ |
| DATA-05 | `core:portability` module: pure-Kotlin writer/reader for v1 (manifest, apps, categories, rules, monthly session CSVs, zip), SHA-256 per file | Round-trip test (write → read → equal); golden-file test against `docs/schemas` sample; reader ignores unknown fields/columns | P1 | M | M4 | ☐ |
| DATA-06 | Device identity + schema change (v2, or v3 if GOAL-10/11 ship first): random `device_id` + editable device label (DataStore); `usage_sessions.device_id` (existing rows = this device) + unique (device_id, package_name, start_ms); stable `uid` for categories and rules (used by the export format) | AutoMigration 1→2 + `MigrationTest`; **ingestion's delete-and-replace is scoped to `device_id = this device`**, so restored/imported sessions survive the next refresh. Note: a reinstall generates a new id (DataStore is wiped), see DATA-09 | P1 | M | M4 | ☐ |

**Export & backup**
| ID | Item | Acceptance criteria | Pri | Size | M | Status |
|----|------|---------------------|-----|------|---|--------|
| DATA-01 | **Export backup**: full history (sessions, app assignments, categories, rules) as a `.zip` archive (format v1) via the system file picker "Save as" (local folder such as Downloads/Documents that survives uninstall, SD card, Drive, any provider) | No permission needed; progress + result shown; works offline; 5 years of typical data exports in < 10 s on the Pixel 9 | P1 | M | M4 | ☐ |
| DATA-07 | Mirror folder: user picks a folder once (SAF document tree, persisted permission); after each ingestion, write only the changed month files + metadata, manifest last | Only the current month (2 at month boundaries) is rewritten; unchanged files skipped by hash; a reader never sees a half-written export (temp file + rename, manifest last) | P2 | L | M4 | ☐ |
| DATA-14 | "Data & backup" screen (from Settings): **Export backup** and **Import backup** first; later mirror folder status (folder, last write, errors), device label | Mirror errors (folder deleted, permission revoked) shown with a "choose folder again" action | P1 | M | M4 | ☐ |
| DATA-17 | **Decided 2026-11-30: keep the OS-managed copy** (option A). `data_extraction_rules.xml` keeps the database + preferences in both Google cloud backup and device transfer, as the safety net until manual export exists. Revisit once DATA-07 (backup folder) runs: option B = drop `database` from `<cloud-backup>`, keep `<device-transfer>` | Recorded in ADR-0012; no change needed now | P1 | S | M4 | ☑ |
| DATA-15 | Scheduled archive backups: weekly `.zip` into the mirror folder, keep the last N (default 4) | Runs in the ingestion worker chain; old archives pruned | P2 | S | M4 | ☐ |
| DATA-13 | Cloud backup guide + verification: Google Drive (one-shot export), a synced local folder (e.g. Syncthing, FolderSync, Autosync), providers that support folder trees (Nextcloud, Dropbox...) | `docs/BACKUP.md` table of what works on the Pixel 9, tested | P2 | S | M4 | ☐ |
| DATA-03 | Verify Android Auto Backup **and device transfer** (new-phone setup) restore history alongside the manual flow (checkpoint excluded → backfill) | Documented result for both paths on the Pixel 9 | P2 | S | M4 | ☐ |
| DATA-11 | Raw SQLite snapshot (`VACUUM INTO`) for an exact same-app restore | Restorable by DATA-08 | P3 | S | — | ☐ |
| DATA-12 | Optional encryption of archives/mirror (password, AES-256-GCM, key from Argon2id/PBKDF2) | Format v1 `encryption` block in manifest; wrong password → clear error | P3 | M | — | ☐ |

**Import & multiple devices**
| ID | Item | Acceptance criteria | Pri | Size | M | Status |
|----|------|---------------------|-----|------|---|--------|
| DATA-08 | **Import backup**: an archive (`.zip`), later also a mirror folder. Validate **everything before writing** (format version, hashes, parse all files), show a preview (devices, date range, sessions, apps, categories, rules), then apply as **one database transaction** | Invalid/partial archive → nothing written; idempotent (same file twice changes nothing); newer export of a device supersedes older rows of that device; local rows of this device are never touched | P1 | L | M4 | ☐ |
| DATA-09 | Device aliases: "treat device X as this phone" so history is one timeline. Two kinds: **same phone** (reinstall, debug → release: per day, this device's own rows win and alias rows for that day are hidden, so no double count with the OS's re-ingested week) and **previous phone** (old → new phone: summed) | Totals for "This phone" include aliases; no day is counted twice after a reinstall; can be undone | P1 | M | M4 | ☐ |
| DATA-18 | **Restore verification runbook on the Pixel 9:** (1) export → uninstall → reinstall → import; (2) import the same file twice; (3) let the next refresh/worker run and confirm restored sessions are preserved and today isn't double counted; (4) restore onto a second phone | All four pass; results in `docs/BACKUP.md` | P1 | S | M4 | ☐ |
| DATA-10 | Device filter in Today / App detail / trends: This phone · All devices · per device | Default "This phone"; filter persisted | P2 | M | M4 | ☐ |
| DATA-16 | Import categories & rules from another device (match by `uid`, then by name; conflicts keep local, report) | Report lists what was added/skipped | P2 | S | M4 | ☐ |

**Retention**
| ID | Item | Pri | Size | M | Status |
|----|------|-----|------|---|--------|
| DATA-02 | Retention setting (keep forever / 1 year / 90 days) + cleanup in worker; never deletes data not yet mirrored/exported if a mirror is configured | P3 | S | — | ☐ |

## REL: Release & distribution
| ID | Item | Pri | Size | M | Status |
|----|------|-----|------|---|--------|
| REL-00 | Run on the Pixel 9 via USB / wireless debugging (`installDebug`), README steps | P1 | S | M1 | ☑ |
| REL-01 | Play developer account; create app; Play App Signing | P2 | S | M5 | ☐ |
| REL-02 | Upload keystore; base64 + passwords as GitHub Environment secrets; offline backup | P2 | S | M5 | ☐ |
| REL-03 | First manual upload to internal track | P2 | S | M5 | ☐ |
| REL-04 | Play service account + Fastlane `internal` lane from CI | P2 | M | M5 | ☐ |
| REL-05 | Play "Permissions declaration" for Usage access (PACKAGE_USAGE_STATS) + Data safety form ("no data collected") | P1 | S | M5 | ☐ |
| REL-06 | Store listing + screenshots (only for a public launch) | P3 | M | — | ☐ |
| REL-07 | Privacy policy page (required by Play for sensitive permissions even without data collection) | P1 | S | M5 | ☐ |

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
