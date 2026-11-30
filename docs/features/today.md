# Feature: Today (daily dashboard)

- **Module:** `feature:today`
- **Backlog epic:** TODAY
- **Status:** daily and range UI implemented; reliability and device validation open.

## Goal
Answer "how long have I been on my phone today, and on what?" at a glance, and the same for any previous day.

## User stories
TODAY-01/02 and RANGE-01–09 are implemented. TODAY-03 is superseded by the hourly Day chart and separate 7d selection. Pending: TRK-13, RANGE-11/12/13, TODAY-05 and GOAL-04/05.
**M2: the screen is range-based** ([time-ranges.md](time-ranges.md), RANGE-03..07, done): a selector
`24h · 48h · 7d · Day · Week · Month · Year` (default Day = the M1 behaviour), ◀ ▶ + "Now" for calendar periods,
period stats (total, "so far", opens, avg/day, change vs the previous period), a chart per period and the period
picker (tap the title; replaces TODAY-04). Still open: long-press a row → Hide / **Don't track**
([do-not-track.md](do-not-track.md)).

## Screens & states
| Screen | States | Notes |
|--------|--------|-------|
| Today | Loading, NoUsageAccess, Success (with/without apps), refreshing | Pull-to-refresh + refresh action; ingests on every resume |
| Refresh status row (TRK-13) | Last refresh failed ("Couldn't update usage. Showing data from 14:05.") or stale (no success for > 2 h, or never) | Stored data stays visible; Retry; access revoked during a refresh switches to NoUsageAccess |
| Period picker | Day: date picker (first recorded day → today); Week/Month/Year: list, newest first | Not shown for 24 h / 48 h / 7 d |
| No data | "No data for this period. Tracking started on …" (+ "pull down to refresh" on the current period) | |
| Goals summary + badges (GOAL-04/05) | Current Day only | "1 of 2 limits respected · 1 of 1 goals reached" under the total; "Near limit" / "Over limit" on rows for the app's own limits |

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
- RANGE-13 (implemented): a current period updates after resume, refresh, successful ingestion (also by the worker) and visible midnight, from one clock snapshot per render. Explicit historical selections stay fixed.
- Days older than the OS log that were never ingested: empty with an explanation.
- Time-zone change: RANGE-11 will reconcile viewing-zone totals and charts (see [time ranges](time-ranges.md)).

## Test plan
`TodayViewModelTest` (default Day, default kind from DataStore, kind switch keeps the place, navigation bounds for
days and weeks, "Now", picker bounds, process death, week setting, ingestion on resume). Preview for a past week.

## Open questions
- Show screen-on time (TRK-06) next to the app total? They differ (launcher time, lock screen).

## Hardening acceptance

Keep the last trustworthy totals visible with freshness and retry when a refresh fails. Distinguish unavailable access, stale data, a known zero day and a date outside available history. Show rolling Other as a separate approximate value when DNT ships. See TRK-13 and [time ranges](time-ranges.md).
