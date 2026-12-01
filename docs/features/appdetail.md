# Feature: App detail

- **Module:** `feature:appdetail`
- **Backlog epic:** DET
- **Status:** detail and range selection implemented; reliability and feature additions open.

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
  ([do-not-track.md](do-not-track.md)). Distinct from the existing "Hide from screen time" action.
- **Category** (DET-03, UX-06): the header shows the current category (or Uncategorized) and "Hidden from screen
  time"; ⋮ → "Change category" opens the picker sheet with "New category", ⋮ → "Hide from screen time" / "Show in
  screen time" toggles hiding. Hiding shows a snackbar with Undo.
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
Hide (⋮ menu) → `AppRepository.setExcluded` (user override; null = default).

## Navigation
Route `AppDetailRoute(packageName, period)`, `period` = `PeriodSelection.encode()` ("WEEK@20415"). The ViewModel
reads both from `SavedStateHandle` by name and writes selector changes back to `period`. Exit: `onBack`.

## Edge cases & errors
- Unknown package (metadata not resolved yet): label falls back to the package name.
- Hidden app: still reachable here, so it can be unhidden (until SET-04 lists hidden apps).

## Test plan
`AppDetailViewModelTest` (day sessions/totals/hourly buckets, opens on the passed range, selector, fallback label,
hide).

## Hardening acceptance

RANGE-13 (implemented): App Detail re-reads the clock and pulls new events on resume, follows successful ingestion and local midnight, and uses one time/zone snapshot for the chart, totals and clipped session rows. A historical selection survives resume and recreation (JVM tests). TRK-11 verifies that uninstalled entries retain their cached identity and usable history. SET-04 provides a recovery route for hidden apps. DNT actions use the planned policy and cutoff described in [do-not-track](do-not-track.md).
