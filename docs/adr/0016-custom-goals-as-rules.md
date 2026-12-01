# ADR-0016: Custom goals are rules with manual entries

- **Status:** accepted 2026-12-01 (D1–D10 decided by the owner); implemented the same day (CUS-01..10), device check
  pending (CUS-13)
- **Date:** 2026-12-01
- **Spec:** [Custom goals](../features/custom-goals.md)

## Context

The owner wants goals the phone can't measure ("Take vitamin D", "Drink 8 glasses of water", "Pay the rent by
5 Dec"), shown and reminded like the screen-time and fitness goals. The app already has one rule model with periods,
active days, statuses, tiles, ordering and a notification planner (ADR-0013, ADR-0015).

## Decision

1. **A custom goal is a `UsageRule`** in `TrackingDomain.CUSTOM` with `RuleTarget.Custom(kind, unit, step, icon)` and
   metric `CUSTOM_COUNT`. Its name is the rule's `targetLabel`. Only "At least" and "Stay under" (no hard limit).
2. **Progress is the sum of manual entries** in a new table `goal_entries` (uid, rule uid, local day, logged at,
   amount, note). An entry belongs to a local day; backdating is allowed, the future is not. Whole numbers only.
3. **New period `Once(start, due?)`** for one-off goals and a new status `OVERDUE`. A reached one-off moves to a
   Completed section the day after; "Do again" copies it.
4. **Archive instead of delete** keeps entries (`archived_at`); delete removes the goal and its entries in one
   transaction and names the entry count first.
5. **Reminders reuse the planner:** off, a fixed minute, or any time in the shared 10:30–18:30 window
   (`reminder_minute`, −1 = any time), in their own channel "Personal reminders", with a "Done"/"+1" action that logs
   without opening the app and never unchecks.
6. **Schema v5** with the additive `MIGRATION_4_5`; no destructive migration.

## Alternatives considered

- **A separate habit feature** with its own tables, screens and notifications: duplicates periods, statuses, tiles
  and planning. Rejected.
- **A counter column on the rule instead of entries:** loses history, undo and per-day totals; can't backdate.
- **Decimal amounts:** rare for habits, complicates input and texts (D7). Later if asked.
- **Streaks in v1:** deferred (D10, CUS-11).

## Consequences

- Every exhaustive `when` over domains, statuses and periods handles the new values; some functions now carry
  `CyclomaticComplexMethod` / `ReturnCount` suppressions (tracked as tech debt in the review).
- The export format needs a new version for custom goals and entries (CUS-12).
- A broadcast receiver (`GoalLogReceiver`, not exported) is the first entry point that writes data outside the UI and
  workers.
- Custom goals are personal notes; they stay on-device like all other data and travel in Android backup.
