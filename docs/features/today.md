# Feature: Today (daily dashboard)

- **Module:** `feature:today`
- **Backlog epic:** TODAY
- **Status:** in progress (code complete, M1)

## Goal
Answer "how long have I been on my phone today, and on what?" at a glance, and the same for any previous day.

## User stories
TODAY-01..03 (done), TODAY-05, GOAL-04/05 (later).
**M2: the screen is range-based** ([time-ranges.md](time-ranges.md), RANGE-03..07, done): a selector
`24h · 48h · 7d · Day · Week · Month · Year` (default Day = the M1 behaviour), ◀ ▶ + "Now" for calendar periods,
period stats (total, "so far", opens, avg/day, change vs the previous period), a chart per period and the period
picker (tap the title; replaces TODAY-04). Still open: long-press a row → Hide / **Don't track**
([do-not-track.md](do-not-track.md)).

## Screens & states
| Screen | States | Notes |
|--------|--------|-------|
| Today | Loading, NoUsageAccess, Success (with/without apps), refreshing | Pull-to-refresh + refresh action; ingests on every resume |
| Period picker | Day: date picker (first recorded day → today); Week/Month/Year: list, newest first | Not shown for 24 h / 48 h / 7 d |
| No data | "No data for this period. Tracking started on …" (+ "pull down to refresh" on the current period) | |

## Data
- `GetPeriodUsageUseCase(period)` (core:domain): clipped per-app totals, chart buckets and stats for the period.
- `observeFirstDay()` (inside the use case result) limits backwards navigation and the picker.
- Selection (`PeriodSelection`: kind + anchor day, null = current) stored in `SavedStateHandle` as one value;
  the last-picked kind becomes the DataStore default (`UserPreferences.defaultPeriodKind`).
- After each refresh the period is re-resolved, so rolling windows end at the new "now".

## Navigation
Entry: tab / start destination. Exits: `onAppClick(packageName, kind, anchor)` → App detail on the same range;
`onGrantAccessClick` → Onboarding.

## Permissions / platform APIs
None directly (reads via repository).

## Edge cases & errors
- Midnight while the screen is open: the "Today" title stays on the selected date; next resume refreshes. (TODO: tick at midnight.)
- Days older than the OS log that were never ingested: empty with an explanation.
- Time-zone change: days follow the current zone (see USAGE_TRACKING.md §4).

## Test plan
`TodayViewModelTest` (default Day, default kind from DataStore, kind switch keeps the place, navigation bounds for
days and weeks, "Now", picker bounds, process death, week setting, ingestion on resume). Preview for a past week.

## Open questions
- Show screen-on time (TRK-06) next to the app total? They differ (launcher time, lock screen).
