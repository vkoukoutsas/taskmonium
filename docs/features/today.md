# Feature: Today (daily dashboard)

- **Module:** `feature:today`
- **Backlog epic:** TODAY
- **Status:** in progress (code complete, M1)

## Goal
Answer "how long have I been on my phone today, and on what?" at a glance, and the same for any previous day.

## User stories
TODAY-01..03 (done), TODAY-05, GOAL-04/05 (later).
**M2: the screen becomes range-based** ([time-ranges.md](time-ranges.md), RANGE-03..07): a selector
`24h · 48h · 7d · Day · Week · Month · Year` (default Day = today's behaviour), calendar navigation, period stats,
period picker (replaces TODAY-04). Long-press a row → Hide / **Don't track** ([do-not-track.md](do-not-track.md)).

## Screens & states
| Screen | States | Notes |
|--------|--------|-------|
| Today | Loading, NoUsageAccess, Success (with/without apps), refreshing | Pull-to-refresh + refresh action; ingests on every resume |

## Data
- `UsageRepository.observeDailyUsage(date)`: per-app totals (excluded apps filtered out).
- `observeDayTotals(date-6, date)`: zero-filled 7-day chart.
- `observeFirstDay()` limits backwards navigation.
- Selected day stored in `SavedStateHandle` (survives rotation and process death).

## Navigation
Entry: tab / start destination. Exits: `onAppClick(packageName, date)` → App detail; `onGrantAccessClick` → Onboarding.

## Permissions / platform APIs
None directly (reads via repository).

## Edge cases & errors
- Midnight while the screen is open: the "Today" title stays on the selected date; next resume refreshes. (TODO: tick at midnight.)
- Days older than the OS log that were never ingested: empty with an explanation.
- Time-zone change: days follow the current zone (see USAGE_TRACKING.md §4).

## Test plan
`TodayViewModelTest` (today's usage, no access, navigation bounds, ingestion on resume). Preview for the Success state.

## Open questions
- Show screen-on time (TRK-06) next to the app total? They differ (launcher time, lock screen).
