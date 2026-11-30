# ADR-0015: Health Connect as the only fitness data source

- **Status:** accepted 2026-11-30 (scope set by the owner); implemented the same day (FIT-01..14), device check pending (FIT-15)
- **Date:** 2026-11-30
- **Spec:** [Fitness](../features/fitness.md)

## Context

The owner wants to track steps, walks, hikes and bike rides next to screen time, with goals and reminders. The data
comes from the phone, a smartwatch and fitness apps. On Android, Health Connect collects all of these and removes the
overlap between sources. The app is local-only, with no INTERNET permission (ADR-0004).

## Decision

1. **Read fitness data only from Health Connect** through `androidx.health.connect:connect-client`, behind a new
   `core:healthconnect` module with `internal` implementations, as in `core:usagestats` (ADR-0007).
2. **Read only.** The app never writes, edits or deletes Health Connect data.
3. **Scope v1: steps, plus walking, hiking, biking and stationary biking sessions.** Other metrics and exercise types
   are not imported. Steps use the aggregate API in hourly buckets, never summed raw records, so Health Connect
   removes the phone/watch overlap.
4. **Store a local copy in Room in a long layout:** `(metric, hour, value)` for hourly data, sessions with a text
   activity key and the raw Health Connect type, and `(session, metric, value)` for per-session values. New metrics
   and activities need code and a one-time import, not a schema change.
5. **Keep everything imported.** Syncs add and update rows; nothing is deleted on disconnect, revoked permission or
   Health Connect auto-delete. The data is in the main database and therefore in Android backup (DATA-17).
6. **Import the full history once,** newest first in resumable chunks, back to the oldest record Health Connect
   returns, with `READ_HEALTH_DATA_HISTORY`. **Then catch up** from the start of the last day with data (never later
   than yesterday) to now, hourly with `READ_HEALTH_DATA_IN_BACKGROUND` and when the app opens.
7. **One rule table for both domains.** Fitness goals are rules with a `metric` and an optional activity group. They
   reuse periods, active days, notification planning and the sent-notification log.

## Alternatives considered

- **Watch or fitness-app APIs (Fitbit Web API, Garmin, Strava):** need INTERNET, accounts and one integration per
  vendor. Rejected (ADR-0004).
- **Phone step sensor or the Recording API:** phone only, so watch-only walks are missed and there are no sessions.
- **Read Health Connect live on every screen:** rate limits, background-read limits and slow year views.
- **Health Connect's Changes API for sync:** follows every edit and delete, but its token expires after about 30
  days and deletions arrive without a time. The owner chose the simpler catch-up window; Re-import covers older edits.
- **Wide hourly table (one column per metric) or daily rows:** a migration per new metric; daily rows can't draw the
  hourly chart and would freeze days in the import-time zone.

## Consequences

- New permissions and Health Connect's required permission-rationale screen. A Play release needs the health-data
  declaration and a privacy policy (REL-05/07).
- One additive schema change (fitness tables, rule `metric` and `target_activity` columns) with a migration test
  (INFRA-14).
- Edits in Health Connect to data older than the catch-up window, and deletions, are not reflected until a manual
  re-import, which still deletes nothing.
- Health data is more sensitive than app usage and now travels in Android backup with the rest of the database.
- Accuracy follows Health Connect: if a watch app doesn't write a type, the app can't show it. FIT-15 checks the
  numbers against the source apps.
