# Feature: App detail

- **Module:** `feature:appdetail`
- **Backlog epic:** DET
- **Status:** in progress (code complete, M1)

## Goal
Understand one app: how much, how often, when, and the trend over the week.

## User stories
DET-01/02 (done), DET-03 (change the app's category, M2), DET-04 (add a goal/limit, M3), DET-05 (all applicable
rules, M3).

## Done in M2
- **Range selector** (RANGE-08): same selector, navigator, picker, stats and chart as the usage screen, for this
  app only (hidden apps included). Opens on the range the usage screen showed. Sessions list (clipped durations) for
  24 h / 48 h / Day; one row per day for 7 d / Week / Month, per month for Year ([time-ranges.md](time-ranges.md)).

## Planned additions
- **Don't track this app** (DNT-03): destructive action with a confirm dialog listing what gets erased
  ([do-not-track.md](do-not-track.md)). Distinct from the existing "Hide from screen time" switch.
- **Category row** (DET-03): shows the current category (or Uncategorized); tap → picker sheet with "New category".
- **Rules section** (DET-05): every rule that covers this app, i.e. its own, its category's and total screen
  time, each with a progress bar, with the nearest threshold first. Example: Instagram shows "Instagram 15/20 min" and
  "Social 45/60 min". "Add limit" opens the rule editor prefilled with this app (DET-04).

## Screens & states
| Screen | States | Notes |
|--------|--------|-------|
| App detail | Loading, Success, "Not used in this period", "No longer installed" | Sessions / day rows newest first |

## Data
`AppRepository.observeApp`, `GetPeriodUsageUseCase(period, packageName)`, and
`UsageRepository.observeSessionsInRange(range, packageName)` for hourly periods.
Hide toggle → `AppRepository.setExcluded` (user override; null = default).

## Navigation
Route `AppDetailRoute(packageName, period)`, `period` = `PeriodSelection.encode()` ("WEEK@20415"). The ViewModel
reads both from `SavedStateHandle` by name and writes selector changes back to `period`. Exit: `onBack`.

## Edge cases & errors
- Unknown package (metadata not resolved yet): label falls back to the package name.
- Hidden app: still reachable here, so it can be unhidden (until SET-04 lists hidden apps).

## Test plan
`AppDetailViewModelTest` (day sessions/totals/hourly buckets, opens on the passed range, selector, fallback label,
hide).
