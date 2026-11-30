# ADR-0015: Health Connect as the only fitness data source

- **Status:** proposed (design approved for planning 2026-11-30, nothing implemented)
- **Date:** 2026-11-30
- **Spec:** [Fitness](../features/fitness.md)

## Context

The owner wants to track steps and workouts next to screen time, with goals and reminders. The data comes from the
phone, a smartwatch and fitness apps. On Android, Health Connect collects all of these and removes the overlap
between sources. The app is local-only, with no INTERNET permission (ADR-0004).

## Decision

1. **Read fitness data only from Health Connect** through `androidx.health.connect:connect-client`, behind a new
   `core:healthconnect` module. Its implementations are `internal`, as in `core:usagestats` (ADR-0007). No Health
   Connect type is visible above it.
2. **Read only.** The app never writes, edits or deletes Health Connect data.
3. **Use the aggregate API for steps, distance and active calories,** in hourly buckets. Never sum raw records:
   Health Connect's aggregation removes the overlap between phone and watch by the user's app priority.
4. **Store a local copy in Room:** hourly buckets keyed by UTC instant and one row per exercise session. Every screen
   reads from Room. Periods are sums over the viewing zone (RANGE-11).
5. **Import the whole history once,** newest first in resumable chunks, back to the oldest record Health Connect
   returns. Request `READ_HEALTH_DATA_HISTORY` so that limit is the user's data, not the 30-day default. Keep in sync
   with the Changes API and `READ_HEALTH_DATA_IN_BACKGROUND`.
6. **One rule table for both domains.** Fitness goals are rules with a `metric`. They reuse periods, active days,
   notification planning and the sent-notification log.

## Alternatives considered

- **Watch or fitness-app APIs (Fitbit Web API, Garmin, Strava):** need INTERNET, accounts and one integration per
  vendor. Rejected (ADR-0004).
- **Phone step sensor (`TYPE_STEP_COUNTER`) or the Recording API:** phone only, so watch-only walks are missed and
  there are no workouts. It would also need its own always-on collection.
- **Read Health Connect live on every screen, no local copy:** simpler storage, but rate limits, background-read
  limits and slow year views. Goals and reminders also need fast local queries.
- **Store daily rows instead of hours:** fewer rows, but no hourly Day chart, and days would be fixed to the zone at
  import time, unlike screen time.

## Consequences

- New permissions and Health Connect's required permission-rationale screen. A Play release needs the health-data
  declaration and a privacy policy (REL-05/07).
- A schema change (fitness tables, rule `metric` column) with a migration and tests (INFRA-14).
- Data can be re-imported, so a broken import is recoverable. Health data's sensitivity raises the bar for the
  privacy text, and the question of Android backup is open.
- Accuracy follows Health Connect: if a watch app doesn't write a type, the app can't show it. FIT-15 checks the
  numbers against the source apps.
