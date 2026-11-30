# ADR-0009: How goals & limits react (notify first, enforce later)

- **Status:** proposed (accept when M3 starts)
- **Date:** 2026-11-30

## Context
The user wants daily limits ("don't exceed") and goals. Android offers third-party apps **no limit callback**:
`registerAppUsageLimitObserver` is a system API used by Digital Wellbeing. See
[USAGE_TRACKING.md §6](../USAGE_TRACKING.md#6-goals-and-limits-how-enforcement-can-work-without-system-apis).

## Decision (proposed)
Escalate in steps and only go further if the previous step proves insufficient in real use:
1. **Progress in the app** (GOAL-01/04/05): no permissions.
2. **Notifications** at 80 % and 100 % from a 15-minute WorkManager check (GOAL-06): adds `POST_NOTIFICATIONS`.
3. **Predicted-hit scheduling** (GOAL-06b): while a limited app has an open session, schedule a one-time check at
   `now + remaining`, which reduces lag to about a minute without polling.
4. **Optional enforcement** (GOAL-07): a short-lived foreground service (`specialUse`) polling every ~5 s only while a
   limited app is open, plus a "time's up" overlay (`SYSTEM_ALERT_WINDOW`) with "close app" / "5 more minutes".
   Decide after living with 1–3 for a few weeks.

Not planned: **AccessibilityService** (policy and privacy cost) and **device-owner suspension** (requires
provisioning a factory-reset phone).

## Consequences
+ Each step adds one permission, with a clear reason. + Steps 1–3 are cheap on battery.
− Notifications can be ignored; a determined user can always bypass self-imposed limits (Digital Wellbeing's
  App timers remain available alongside).
