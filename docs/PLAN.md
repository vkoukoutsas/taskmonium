# Plan / roadmap

Approach: **thin vertical slices**. Every milestone ends with something installed and used on the Pixel 9.
Milestones are ordered by value: first trustworthy daily numbers, then categories, then goals and limits, then polish
and distribution. Item IDs refer to [BACKLOG.md](BACKLOG.md).

```mermaid
gantt
    dateFormat  YYYY-MM-DD
    title Indicative roadmap (part-time pace, adjust freely)
    section Foundation
    M0 Skeleton & toolchain            :done, m0, 2026-11-30, 1d
    M1 Daily tracking (on the Pixel 9) :active, m1, 2026-12-01, 10d
    section Core value
    M2 Ranges + do-not-track + categories :m2, after m1, 24d
    M3 Goals & limits                  :m3, after m2, 21d
    M4 Data portability                :m4, after m3, 18d
    M5 Polish & distribution -> 1.0    :m5, after m4, 14d
    section Later
    Phase 2 (web, widget, weekly...)   :p2, after m5, 60d
```

---

## M0: Skeleton & toolchain *(done)*
**Goal:** the project builds and CI is defined.
- INFRA-01 `applicationId` = `com.vkoukoutsas.taskmonium`
- INFRA-02 wrapper, catalog, compileSdk/targetSdk 37, first green build
**Exit (met):** `./gradlew assembleDebug testDebugUnitTest lintDebug :app:assembleRelease` passes locally.

## M1: Daily tracking *(current: code complete, needs device validation)*
**Goal:** open the app on the Pixel 9 and trust the numbers for today and the last days.
- ONB-01/02 onboarding and usage access handling
- TRK-01..04 event source, sessionizer, ingestor, hourly worker; TRK-05 ingestor integration test
- TODAY-01..03 daily dashboard, day navigation, 7-day chart
- DET-01/02 app detail, hide app
- SET-01 settings basics; UI-01/02 shell; DES-01/04 theme + components
- **TRK-09 accuracy runbook against Digital Wellbeing for a week**: the real exit criterion
- INFRA-02b catalog bump, INFRA-03 lint/format, INFRA-04 GitHub repo
**Exit:** a week of daily use; totals within about 5 % of Digital Wellbeing; history older than the OS log still there.

## M2: Time ranges, do-not-track, categories
**Goal:** "how much in the last 24 h / this week / in September?", "stop tracking this app", and "how much Social
vs Work vs Games?". Order inside the milestone: **DNT first** (small, privacy, and its migration is the first schema
change), then **RANGE** (the period selector is reused by categories), then **CAT**.
- DNT-01..08 do-not-track: ingestion filter, purge in one transaction + secure delete, App detail action, Not tracked
  list, track again ([features/do-not-track.md](features/do-not-track.md), ADR-0014)
- ☑ RANGE-01..09 rolling 24 h / 48 h / 7 d and calendar Day / ISO Week / Month / Year, charts, navigation, averages,
  period picker, App detail ranges ([features/time-ranges.md](features/time-ranges.md)). Implemented 2026-11-30
  ahead of DNT; first full test run pending.
- CAT-01..05 categories tab (one category per app, Uncategorized group, drill-down), seeding from
  `ApplicationInfo.category`, bulk assignment, breakdown chart, CRUD
- CAT-06 retroactive category totals stated in the UI; CAT-07 category delete handles its rules in one transaction (ADR-0013)
- TODAY-05 category breakdown on Today, DET-03 category from detail
- TRK-06 unlocks; SET-04 hidden apps list; INFRA-05/06/08/14 quality gates
**Exit:** an untracked app leaves no trace in the database; week 48, November 2026 and the last 48 h show correct
totals (spot-checked against day views); every app you use daily has a category.

## M3: Goals & limits
**Goal:** decide how much time you *want* to spend, and be told when you're over.
Read [USAGE_TRACKING.md §6](USAGE_TRACKING.md#6-goals-and-limits-how-enforcement-can-work-without-system-apis) and ADR-0009 first.
- GOAL-01/02 rule editor + daily progress view (progress and warnings first; blocking stays GOAL-07)
- GOAL-09 overlapping rules (app + category + total count the same minutes); DET-05 all applicable rules on App detail
- GOAL-11 typed rule targets with an FK; GOAL-10 daily result snapshots, **before** GOAL-03 history and streaks (ADR-0013)
- GOAL-03..05 history and streaks, Today summary and badges
- GOAL-06 notifications at 80 % / 100 % (WorkManager 15 min), GOAL-06b predicted-hit scheduling
- RANGE-10 periods in Categories and Goals (goal results over a week/month)
- DET-04 goal from detail
**Exit:** you set a limit on your most-used app and a minimum goal on a learning app; for a week you get warned on
time and see your streaks.

## M4: Data portability
**Goal:** your history lives outside the app too: backed up where you choose, readable by other tools (the future
web platform), importable on another phone or build. Read [features/portability.md](features/portability.md),
[EXPORT_FORMAT.md](EXPORT_FORMAT.md) and ADR-0012 first.
Room stays the live database; files are copies.
- **Phase A, manual export & restore:**
  - DATA-04 format v1 finalized + schemas + sample; DATA-05 `core:portability` writer/reader
  - DATA-06 device identity + ingestion only replaces this device's rows (protects restored history)
  - DATA-01 Export backup, DATA-08 Import backup (validate first, preview, one transaction), DATA-14 Settings entry
  - DATA-18 restore runbook on the Pixel 9; DATA-03 Auto Backup + device transfer; DATA-17 (decided: keep the OS cloud copy)
  - DNT-09 exports exclude not-tracked apps; import drops them; the not-tracked list travels as a setting
- **Phase B, automation:** DATA-07 mirror folder (incremental), DATA-15 weekly archives, DATA-09 aliases (same
  phone / previous phone), DATA-10 device filter, DATA-16 categories/rules import, DATA-13 cloud guide

This milestone doesn't depend on M2/M3 (only DATA-16 needs categories/rules), so it **can be pulled forward**,
e.g. right after M1, if moving to a new phone or a release build comes first. Doing DATA-06 early is cheapest:
every later schema change then builds on v2.

**Exit:** the mirror folder on the Pixel 9 stays current for a week; a second phone imports it without duplicates;
a sample export opens in DuckDB/pandas using only EXPORT_FORMAT.md.

## M5: Polish & distribution → 1.0
- A11Y-01, I18N-01, DES-03, UI-03, SET-03, DATA-03, INFRA-09/10/11 (DES-02 tabular figures: done early)
- REL-01..05, REL-07 Play internal track (optional for a personal app; sideloading via `installDebug` works throughout)
- Moving from the debug build to the release build: export (DATA-01) from debug → import into release → alias (DATA-09)
**Exit:** a release build installed from the Play internal track (or a signed sideload) is the only Taskmonium on the
phone, with the full history imported.

## Later
- GOAL-07 enforcement (overlay), only if notifications prove insufficient (ADR-0009)
- Phase 2: **WEB** platform (reads exports locally in the browser), WID widget, WEEK weekly report, FOCUS, NOTIF,
  WEAR, SYNC, and **ACCT** Google sign-in only together with a hosted feature (SYNC / hosted WEB,
  [features/account.md](features/account.md))
