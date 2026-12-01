# Feature: Fitness (steps and activities from Health Connect)

> **Since 2026-12-01 (D-5):** the Goals tab is one list for every area (no domain tabs, no summary card, no pages)
> and the editor says "At least" / "At most" with an "Alert me when I get close" switch instead of Limit / Stay under.
> See [DESIGN.md](../DESIGN.md) "Goals", "Goal editor" and "Words we use". The text below is the earlier design.
- **Modules:** `core:healthconnect` (new, the only code that sees Health Connect), `feature:fitness` (new),
  `core:database`, `core:data`, `core:domain`, `core:work`, `feature:goals`, `feature:settings`, `feature:onboarding`
- **Backlog epic:** FIT
- **Decision:** [ADR-0015](../adr/0015-health-connect-fitness-source.md)
- **Status:** implemented 2026-11-30 (FIT-01..14), JVM-tested; not yet run on the phone (FIT-15). Decisions are at
  the end; implementation notes follow them.

## Goal

Track steps and walks, hikes and bike rides next to screen time, with the same periods, goals and reminders. The app
reads the data **Health Connect** already holds, merged from the phone, the watch and fitness apps. It never talks to
a watch, a fitness app or a step sensor directly, and it never writes to Health Connect.

The app gets two areas: **Screen time** (usage, categories, app detail) and **Fitness** (steps, activities). Goals are
split the same way, on screen and in the code.

## Scope (decided 2026-11-30)

| Tracked now | Health Connect source | Notes |
|-------------|-----------------------|-------|
| **Steps** | `StepsRecord.COUNT_TOTAL` aggregate, per hour | the only hourly metric for now |
| **Walking & hiking** | `ExerciseSessionRecord` types `WALKING`, `HIKING` | one activity group |
| **Cycling** | types `BIKING`, `BIKING_STATIONARY` | one activity group. Health Connect has no e-bike type: e-bike rides arrive as `BIKING`, so they count as cycling |

Everything else is ignored for now: distance, calories, heart rate, sleep, floors, and every other exercise type
(running, strength, yoga…). Sessions of other types are not read into the database at all.

**Built to grow.** The tables store a metric name and an activity type as text, so adding distance, calories,
running or a new activity group later is a code change plus a one-time import for the new item. No schema change.
See [Adding data later](#adding-data-later).

**Why aggregates for steps.** When the phone and the watch both count steps, Health Connect holds both records. Its
aggregate API removes the overlap using the app priority set in Health Connect. Summing raw records would count the
same walk twice, so the app never does that.

**Why activity minutes are computed.** The watch and a cycling app can both record the same ride. The app stores both
sessions and counts minutes from the **union** of their time intervals, as the sessionizer does for screen time. The
list shows overlapping sessions once, with "Also recorded by …".

## Data model

### core:model (pure Kotlin)

```kotlin
enum class TrackingDomain { SCREEN_TIME, FITNESS }

/** Values Health Connect aggregates over time. Only STEPS is imported now. */
enum class FitnessMetric(val key: String) { STEPS("steps") /* later: DISTANCE, ACTIVE_KCAL, FLOORS */ }

/** Activity types the app knows, mapped from Health Connect's exercise types. Stored by key. */
enum class ActivityType(val key: String) { WALKING("walking"), HIKING("hiking"),
                                           BIKING("biking"), BIKING_STATIONARY("biking_stationary") /* later: RUNNING… */ }

/** What goals and the Fitness tab group by. */
enum class ActivityGroup(val types: Set<ActivityType>) {
    WALKING_HIKING(setOf(WALKING, HIKING)), CYCLING(setOf(BIKING, BIKING_STATIONARY))
}

/** The one place that says what is imported. Growing it triggers a one-time import of the new items. */
object TrackedFitnessData { val metrics = setOf(FitnessMetric.STEPS); val activities = ActivityType.entries.toSet() }

data class FitnessHour(val metric: FitnessMetric, val startMillis: Long, val value: Double)  // no row = no data
data class ActivitySession(val id: String, val start: Long, val end: Long, val type: ActivityType, val title: String?,
                           val sourcePackage: String, val activeMillis: Long, val manual: Boolean,
                           val values: Map<FitnessMetric, Double>)  // steps now; distance etc. later
```

### Database: schema v4 (one additive migration)

v4 is the next schema change. If GOAL-10 or DATA-06 lands first, this becomes v5. Either way it only adds tables and
columns. A JVM migration test covers it (`MigrationJvmTest`), plus a device test once the TRK-09 freeze lifts.

```sql
-- One row per metric per hour. "Long" layout: a new metric is a new key, not a new column.
CREATE TABLE fitness_hourly (
  metric          TEXT    NOT NULL,              -- 'steps' now
  start_ms        INTEGER NOT NULL,              -- UTC instant of the hour's start
  value           REAL    NOT NULL,              -- no row = Health Connect had no data
  synced_at_ms    INTEGER NOT NULL,
  PRIMARY KEY (metric, start_ms)
);

CREATE TABLE activity_sessions (
  hc_id            TEXT    NOT NULL PRIMARY KEY, -- Health Connect record id
  start_ms         INTEGER NOT NULL,
  end_ms           INTEGER NOT NULL,
  zone_offset_s    INTEGER,                      -- recording offset, for "07:10 London time"
  hc_type          INTEGER NOT NULL,             -- raw Health Connect exercise type, kept for remapping
  activity         TEXT    NOT NULL,             -- ActivityType key: 'walking', 'hiking', 'biking', ...
  title            TEXT,
  source_package   TEXT    NOT NULL,             -- data origin
  recording_method INTEGER,                      -- manual entry, automatic, active
  active_ms        INTEGER NOT NULL,             -- duration minus pauses
  last_modified_ms INTEGER NOT NULL,
  synced_at_ms     INTEGER NOT NULL
);
CREATE INDEX index_activity_sessions_start_ms ON activity_sessions(start_ms);

-- Per-session values, same long layout: steps during the session now; distance, kcal, heart rate later.
CREATE TABLE activity_session_values (
  session_id  TEXT NOT NULL REFERENCES activity_sessions(hc_id) ON DELETE CASCADE,
  metric      TEXT NOT NULL,
  value       REAL NOT NULL,
  PRIMARY KEY (session_id, metric)
);

ALTER TABLE usage_rules ADD COLUMN metric TEXT NOT NULL DEFAULT 'SCREEN_TIME';
ALTER TABLE usage_rules ADD COLUMN target_activity TEXT;  -- activity group key; NULL = any tracked activity
```

**Hours, not days.** Hourly buckets keyed by the UTC instant. Days, weeks, months and years are sums of the hours in
the period's `[from, to)` in the **viewing zone**, the same rule RANGE-11 applies to screen time. One table serves the
hourly Day chart, every calendar period and travel. Five years of steps are about 44,000 rows. In zones with a 30- or
45-minute offset a day edge can be off by part of an hour; this is accepted.

**Why the long layout.** A wide table (`steps`, `distance`, `kcal` columns) needs a migration for every new metric.
With `(metric, start_ms, value)`, distance is just rows with `metric = 'distance'`. Queries filter by metric and use
the primary key. The same holds for per-session values. Activity types are text keys plus the raw Health Connect
type, so new activities or a different grouping need no migration either.

**Nothing is deleted.** Imported rows are kept: when Health Connect deletes old data (its auto-delete setting),
when permissions are revoked, and when the user disconnects. A sync only adds or updates rows.

### Rules: one table for both domains

`usage_rules` stays the single rule table, so periods, active days, on/off, uid and notifications are shared
(FIT-12).

| Column | Screen-time rule | Fitness rule |
|--------|------------------|--------------|
| `metric` | `SCREEN_TIME` (default for existing rules) | `STEPS`, `ACTIVITY_MINUTES`, `ACTIVITY_SESSIONS` (later `DISTANCE`, …) |
| `target_type` | `APP`, `CATEGORY`, `TOTAL` | `FITNESS` |
| `target_activity` | NULL | for activity metrics: `WALKING_HIKING`, `CYCLING`, or NULL = any tracked activity |
| `minutes_per_day` | minutes for the period | the **amount** for the period in the metric's unit: steps, minutes or sessions |
| `type` | LIMIT, MAX_GOAL, MIN_GOAL | MIN_GOAL (v1); MAX_GOAL possible later; LIMIT not offered |

The column name `minutes_per_day` stays (renaming means another table rebuild); the entity maps it to `amount`.
Metric and activity are text, so new kinds of goals need no migration.

```kotlin
enum class RuleMetric(val domain: TrackingDomain) { SCREEN_TIME(..), STEPS(..), ACTIVITY_MINUTES(..), ACTIVITY_SESSIONS(..) }
sealed interface RuleTarget { ...; data class Fitness(val metric: RuleMetric, val group: ActivityGroup?) : RuleTarget }
UsageRule(..., target, type, amount /* was targetMinutes */, ...)
```

`UsageRule.problems()` checks the amount per day of the period: steps 100–100,000, activity minutes 1–1,440,
sessions 1–10. A fitness rule can't be a LIMIT.

## Reading Health Connect: core:healthconnect

Same pattern as `core:usagestats`: interfaces in the module, `internal` implementations, no Health Connect type above
it.

| Interface | Does |
|-----------|------|
| `HealthAvailability` | `status()`: Available, NotInstalled, UpdateRequired, Unsupported (`HealthConnectClient.getSdkStatus`); `features()`: history and background reads available? |
| `HealthPermissions` | the permission set for `TrackedFitnessData`, `granted()`, and the request contract the UI uses |
| `HealthDataSource` | `hourly(metric, from, to)` (`aggregateGroupByDuration`, 1 h); `sessions(from, to, types)` (paged, filtered to tracked types); `sessionValue(session, metric)`; `oldestRecord(kind)` |

Failures map to one result type: `NoPermission`, `RateLimited`, `Unavailable`, `Failed(cause)`. A failed read is never
treated as zero.

### Permissions

| Permission | Why | Without it |
|------------|-----|------------|
| `health.READ_STEPS` | steps | Steps shows "Not allowed" |
| `health.READ_EXERCISE` | walks, hikes and rides (Health Connect gives all session types; the app keeps only the tracked ones) | Activities show "Not allowed" |
| `health.READ_HEALTH_DATA_HISTORY` | data older than 30 days before the first grant | the import stops at that limit and says so |
| `health.READ_HEALTH_DATA_IN_BACKGROUND` | hourly sync and fitness reminders | sync only while the app is open; fitness reminders off, with an explanation |

Health Connect also requires, or the permission dialog doesn't open:
- an activity for `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` and an `activity-alias` for
  `android.intent.action.VIEW_PERMISSION_USAGE` with category `android.intent.category.HEALTH_PERMISSIONS`. Both show
  the privacy text: read only, stays on the phone, no internet.
- `<queries>` for `com.google.android.apps.healthdata` (Android 12–13, where Health Connect is an app; minSdk is 31).
- For a Play release: the health-data declaration and a privacy policy (REL-05/07). Sideloaded builds don't need them.

On the Pixel 8 Pro (Android 14+) Health Connect is part of the system. History and background reading are optional
features; the app checks `features()` before offering them.

## Sync

`HealthConnectSync` in `core:data`, a `@Singleton` with a `Mutex` like `UsageIngestor`, is the only writer of the
fitness tables. Screens read from Room.

### 1. Historic import: today back to the oldest data (FIT-06)

A one-time, resumable job, `FitnessHistoryImportWorker` (unique work, KEEP). It runs when Health Connect is first
connected, and for new items when `TrackedFitnessData` grows.

1. **Find the oldest record.** For steps and for tracked sessions, read one record in ascending order from the
   earliest time (`pageSize = 1`). The earliest is the **floor**. Without the history permission Health Connect itself
   stops at 30 days before the first grant; the floor shows that.
2. **Import newest first** in **7-day chunks** from today back to the floor, so recent weeks appear within seconds.
   - Steps: one `aggregateGroupByDuration` call per chunk (168 hourly buckets), upserted by `(metric, start_ms)`.
   - Sessions: `readRecords` for the chunk, paged, keeping tracked types only. Each session gets its steps
     (aggregate over its time range, its own source only). Upserted by `hc_id`.
3. **Save the cursor after every chunk** in DataStore `health_sync`: `importCursor`, `importFloor`, imported items.
   An interrupted worker continues from the cursor. Upserts make a repeated chunk harmless.
4. **Rate limits:** a short pause between chunks; on `RateLimited`, save the cursor and `Result.retry()` with backoff.
5. **Finish** at the floor: record the oldest imported day. If the floor probe fails, walk back until 12 empty chunks
   in a row (about 3 months), hard stop 2010-01-01.

Progress = days imported ÷ (today − floor), shown as "Importing history… back to March 2023 · 64 %". Until it
finishes, older periods say "Still importing", not "No data". Five years is about 260 aggregate calls plus session
reads: minutes in the foreground, possibly an hour in the background because of stricter limits.

### 2. Catch-up sync: from the last day of data to now (FIT-07)

`FitnessSyncWorker` runs hourly, on resume of the Fitness and Goals tabs, and before each fitness reminder check.

```
start = start of the local day of the newest data in the database (latest steps hour or session)
        but never later than the start of yesterday
end   = now
```

1. Re-aggregate steps per hour for `[start, end)` and upsert them.
2. Read tracked sessions overlapping `[start, end)`, upsert them and their values.
3. Save `lastSyncAt`. Nothing is deleted.

Why this window:
- **The whole last day is read again,** not just the time since the last sync. Data recorded later in that day
  (a walk the watch uploads hours afterwards) is picked up.
- **Never later than yesterday:** the phone counts steps right after midnight, so "the last day with data" is often
  already today. A watch that uploads last evening's hike at 01:00 would then be missed. Starting at yesterday at the
  latest catches it. It's one extra day in the same call.
- **Gaps fill themselves:** if the phone was off for five days, the newest data is five days old, so the next sync
  covers those five days.
- **Cost:** usually one aggregate call and one session read per sync.

Trade-off: an edit in Health Connect to data older than that window (say, a ride from last month corrected in the
cycling app) isn't seen. **Settings → Re-import history** reads everything again and upserts it, still deleting
nothing. A deleted session stays in the app; hiding it in the app could come later (FIT-19).

### 3. Disconnect (FIT-11)

**Disconnect** revokes the app's Health Connect permissions and stops the workers. **Imported data is kept** and shown
as "Not connected since 12 Dec". Fitness goals are paused. Reconnecting resumes the catch-up sync from the last data
day, which covers the gap. A revoked permission outside the app behaves the same way, with a "Reconnect" action.

## Adding data later

1. Add the metric or activity type to `FitnessMetric` / `ActivityType` (and a group if needed), its permission to
   `HealthPermissions`, and the new entry to `TrackedFitnessData`.
2. On the next start, the sync sees items in `TrackedFitnessData` that `health_sync` hasn't imported yet and runs the
   historic import for **only those items**, back to their own floor.
3. No schema change: rows use the new key in the existing tables. Goals get a new `RuleMetric` value.

## Domain (core:domain)

| Use case | Does |
|----------|------|
| `GetFitnessSummaryUseCase(period, clock)` | steps total, daily average over elapsed days (RANGE-12 rule), change vs previous period, chart buckets (hour / day / month), activity minutes and sessions per group |
| `ObserveActivitySessionsUseCase(period)` | sessions in the period, overlaps grouped |
| `EvaluateFitnessRulesUseCase(rules, clock)` | progress of fitness rules over each rule's window (same `RulePeriod.windowFor`) |
| `ObserveRuleProgressUseCase` | merges the two evaluators; each item carries its `TrackingDomain` |
| `CheckRuleNotificationsUseCase` | refreshes **only the domains with enabled rules**; a failed screen-time refresh silences only screen-time notifications, a failed Health Connect sync only fitness ones |

`RuleProgress` moves from minutes to amounts: `used` and `target` in the metric's unit, plus the metric.
`Amounts.format(metric, n)`: "8,412 steps", "45m", "3 rides".

## Goals for fitness

The same rule features as screen time: every day, each week, each month or custom dates; active days; on/off.

| Goal | Rule |
|------|------|
| 8,000 steps a day | `STEPS`, MIN_GOAL, 8000, daily |
| 60,000 steps a week, so a lazy Sunday is fine | `STEPS`, MIN_GOAL, 60000, weekly |
| 30 minutes of walking or hiking a day | `ACTIVITY_MINUTES`, `WALKING_HIKING`, 30, daily |
| 3 rides a week (bike, e-bike or static bike) | `ACTIVITY_SESSIONS`, `CYCLING`, 3, weekly |
| 10 hours of cycling in May | `ACTIVITY_MINUTES`, `CYCLING`, 600, custom dates |
| 150 active minutes a week, any tracked activity | `ACTIVITY_MINUTES`, NULL, 150, weekly |

Statuses: ON_TRACK → REACHED. A goal with no data for today shows "No data yet" (not "0 steps") until Health Connect
has a record for the day.

## Notifications for fitness (FIT-14)

Same planner and once-per-key log as screen time (`uid|remind|day`, `uid|reached|windowStart`). Goals only, no
limits. Own channel, **"Fitness reminders"**, so either domain can be muted in Android settings.

| State | Title / text |
|-------|--------------|
| Steps, under 10 % of the goal | "Time for a walk" / "Only 640 steps so far. Your goal is 8,000 today." |
| Steps, in progress | "Steps: 4,210 of 8,000" / "3,790 to go, about 40 minutes of walking." (100 steps a minute) |
| Walking & hiking, not started | "Time for a walk" / "No walk or hike yet today. Your goal is 30m." |
| Activity minutes, in progress | "Walking & hiking: 20m of 30m" / "Only 10m left to reach today's goal." |
| Rides, weekly | "Cycling: 2 of 3 rides this week" / "One more ride to go, 3 days left." |
| Longer periods | add the pace, as screen time does: "about 9,000 steps a day for 4 days" |
| Goal reached (switch, default on) | "Goal reached: 8,000 steps" / "8,412 steps today. Nice walk." |

Timing (decided 2026-11-30: the same window as screen time): once a day at a random time 10:30–18:30, fixed per
rule and day, sendable until 19:30 (as GOAL-08).

**Freshness.** Run the catch-up sync before the check. Send nothing if it fails or background access is missing.
Watches upload late, so "not started" is sent only after a successful sync in this run, and the text says what Health
Connect shows ("No walk in Health Connect yet today") rather than claiming the user did nothing.

## UI and navigation

### Two areas in the bottom bar (FIT-10)

**Decided 2026-11-30: option A.** Options compared:

| Option | Bottom bar | Categories | Strength | Weakness |
|--------|------------|------------|----------|----------|
| **A (chosen)** | Screen time · Fitness · Goals · Settings | "Apps \| Categories" inside Screen time | two equal areas, one tap between them, Goals in one place | Categories is one tap deeper |
| B | Today · Categories · Fitness · Goals · Settings | own tab | nothing moves | five tabs, three of them screen time; the two areas don't read as equals |
| C | area switch in the top bar; per area: Overview · Details · Goals, plus Settings | inside the Screen time area | each area is a clean mini-app | switching areas takes two taps; Goals splits into two places, against the "one Goals tab, split inside" requirement |

Option A:

```
 ┌──────────────────────────────────────────────────┐
 │  Screen time   Fitness   Goals   Settings         │
 └──────────────────────────────────────────────────┘
```

- **Screen time** is today's Today tab, renamed, with Categories inside it: "Apps | Categories" under the title.
- **Fitness** is new.
- **Goals** has top tabs "Screen time | Fitness".
- **Settings** gets a Health Connect section.
- "Show fitness" in Settings hides the Fitness tab and the Goals fitness tab, and stops all Health Connect reads.

### Fitness tab (FIT-08)

```
 Fitness                                       ⟳
 [24h 48h 7d Day Week Month Year]
   ◀  Week 49 · 30 Nov – 6 Dec  ▶
 [Steps] [Walking & hiking] [Cycling]             ← chips
 54,210 steps        avg 7,744 / day   ▲ 12 %
 ▁▃▅█▂▆▄  (daily bars; hourly on Day)
 Goals this week
   8,000 steps a day          Today 4,210 / 8,000
   3 rides a week             2 / 3 · 3 days left
 Activities
   Walk · Tue 07:10 · 42m · 4,980 steps            ›
   Ride · Sat 10:00 · 1h 35m                       ›
 Updated 10:42 · from Fit, Pixel Watch
```

- The same range selector and navigation as Screen time (`UsagePeriod`, RANGE-01–09).
- Chips: **Steps** (steps total and chart), **Walking & hiking** and **Cycling** (minutes per bucket and session
  count for that group).
- Fitness goals active in the period. Tap → editor.
- Activities in the period, overlaps grouped. Tap → **Activity detail** (FIT-09): type, time, duration, active time,
  steps, source app, "Added manually" if so, "Open in" the source app.
- Status line with the same states as screen time (TRK-13): updated time, sources, Retry.

| State | Shows |
|-------|-------|
| Health Connect not installed or needs an update (Android 12–13) | explainer + "Get Health Connect" / "Update" |
| Not connected | what is read and why, privacy line, "Connect Health Connect" |
| Steps or exercise not allowed | that chip says "Not allowed" + "Allow" |
| Importing history | progress card; recent data already shown; older periods say "Still importing" |
| No data for the period | "No steps in Health Connect for this week" (not 0) |
| Background access off | note: "Updates when you open the app. Allow background access for hourly updates and reminders." |
| Disconnected | imported data shown, "Not connected since …", Reconnect |
| Ready | as above |

### Goals tab split (FIT-13)

```
 Goals
 [ Screen time | Fitness ]            ← top tabs, remembered
 sections ...                                  [ + Add ]
```

- **Screen time:** exactly today's tab.
- **Fitness:** summary ("1 of 2 goals reached · 4,210 steps today"), sections Goals / Not active today / Paused, and
  Health Connect banners (not connected, background off, sync failed, importing).
- **Add** opens the editor of the visible tab. A notification tap opens the right tab.
- Shared in `core:ui`: progress row, period section, day chips, status colors. Each domain has its own editor:

| Step | Screen-time editor | Fitness editor |
|------|--------------------|----------------|
| What | an app / a category / all screen time | Steps · Walking & hiking · Cycling · Any activity |
| Measure | — | for activities: minutes or number of sessions |
| Type | At least / Limit / Stay under | At least (only option in v1, control hidden) |
| Amount | minutes, presets 15/30/60/120 | steps 5k/8k/10k/12k; minutes 20/30/45/60 (week: 150); sessions 1/2/3/5 |
| Period, days, on/off | shared | shared |

### Onboarding (FIT-10)

After usage access, an optional page: "Also track steps, walks and rides? Taskmonium can read them from Health
Connect." **Connect** / **Not now**.

### Settings → Health Connect (FIT-11)

| Row | Content |
|-----|---------|
| Status | Connected / Not connected / Needs update, with the action |
| Data read | Steps, Exercise (walks, hikes, rides): allowed or not → "Manage in Health Connect" |
| Past data | "Read all past data": allowed / off (explains the 30-day limit) |
| Background | "Hourly updates and reminders": allowed / off |
| History | "Imported back to 14 Mar 2023" or progress; **Re-import history** |
| Sync | last successful sync, Retry |
| Show fitness | hides the Fitness tab and stops reading |
| Disconnect | revokes access; imported data is kept |

## Navigation

- New top-level route `FitnessRoute`, and `ActivityDetailRoute(hcId)`.
- `GoalsRoute(domain: TrackingDomain = SCREEN_TIME)`; `RuleEditorRoute` gains `domain` and an optional `metric`.
- `feature:fitness` exposes `fitnessScreen(onActivity, onEditRule, onAddGoal)`. `AppNavHost` wires it to
  `feature:goals`; feature modules still don't depend on each other.

## Privacy and backup

- Everything stays on the phone. No INTERNET permission, no account (ADR-0004). Read only.
- **Backup (decided 2026-11-30):** the fitness tables are in the main database, so Android backup and device transfer
  include them, as for usage history (DATA-17). `data_extraction_rules.xml` needs no change. `health_sync` lives in
  its own DataStore file, which (like the ingestion checkpoint) is not backed up: after a restore the history import
  runs again over the restored rows (upserts, nothing deleted) and the catch-up starts from the restored newest data.
  The "Show fitness" and "Goal reached" switches are user preferences and are backed up.
- The privacy text (onboarding, rationale activity, Settings) says what is read and that it stays on the phone.
- Export (DATA epic): a later format version adds the fitness tables (FIT-16).

## Edge cases

- **Two sources for the same steps:** Health Connect's aggregate handles it by the app priority in Health Connect
  settings. The app shows the sources and links there.
- **The same walk or ride from two apps:** stored twice, minutes from the union, listed once.
- **E-bike:** recorded as `BIKING` by Health Connect, so it counts as cycling. A separate e-bike group would need the
  title or source app to tell them apart (later, if wanted).
- **Late watch upload:** the catch-up window re-reads the last data day and yesterday.
- **Manual entries:** counted, as Health Connect counts them; marked "Added manually".
- **Travel and DST:** hours are UTC instants, periods follow the viewing zone; activity times show the recorded
  offset when it differs.
- **Health Connect auto-delete or a deleted record:** the app keeps what it imported.
- **Permission revoked mid-import:** the worker stops with its cursor saved and resumes after reconnecting.
- **Rate limit:** retry with backoff; the UI says "Importing… paused, continues later".
- **No Health Connect** (work profile, unsupported device): the Fitness tab explains it and offers to hide fitness.

## Test plan

- **JVM, `core:healthconnect`:** adapter tests with the `connect-testing` fake client: permissions, paging, type
  filtering, failure mapping.
- **JVM, `core:data`:** `HealthConnectSync` against a fake `HealthDataSource`: import newest first, resume after
  interruption, floor and empty-chunk stop, rate-limit retry, idempotent re-import; catch-up window (newest data
  today → starts yesterday; five-day gap → starts five days ago; late upload into the last day is picked up); nothing
  deleted; a new tracked item imports only that item.
- **JVM, Room on Robolectric:** fitness DAO (period sums across DST and a 30-minute-offset zone, no row vs 0, cascade
  of session values), migration v3 → v4 with populated rules (existing rules become `SCREEN_TIME`).
- **JVM, domain:** fitness evaluator (steps daily and weekly, minutes and sessions per group, union of overlapping
  sessions), planner texts for each state, per-domain refresh gating.
- **ViewModels:** Fitness (each state), Goals split (tab memory, deep link), fitness editor validation.
- **On the Pixel 8 Pro (FIT-15):** compare a week of daily steps and walks/rides with the Fit and watch apps; measure
  the full-history import; check a reminder after a late watch upload.

## Open decisions

All decided 2026-11-30:
- Steps only, plus walking/hiking and cycling (incl. static bike and e-bike); fixed activity groups.
- Keep all imported data, no delete on disconnect; catch-up sync from the last data day; fitness data in the backup.
- Schema open to more metrics and activities.
- **Tabs: option A**, four tabs (Screen time · Fitness · Goals · Settings), Categories inside Screen time, Goals one
  tab split Screen time | Fitness.
- **Reminder window:** fitness uses the same 10:30–18:30 window as screen time (sendable until 19:30).

No open decisions remain for v1.

## Implementation (2026-11-30)

| Piece | Where |
|-------|-------|
| Model | `core:model` `Fitness.kt` (`TrackingDomain`, `FitnessMetric`, `ActivityType`, `ActivityGroup`, `TrackedFitnessData`, `ActivityCluster`, sync and import states), `RuleMetric` and `RuleTarget.Fitness` in `UsageRule.kt`, `Amounts` in `RuleTexts.kt` |
| Health Connect | `core:healthconnect`: `HealthDataSource`, `HealthConnectStatus`, `HealthConnectDataSource` (client 1.1.0), `HealthPermissionNames`; manifest permissions and `<queries>` |
| Database | schema v4, `MIGRATION_3_4`, `FitnessHourEntity`, `ActivitySessionEntity`, `ActivitySessionValueEntity`, `FitnessDao` |
| Sync | `core:data` `HealthConnectSync` (`catchUp`, `importHistory`, `itemsToImport`), `FitnessRepository`; DataStore `health_sync` (`HealthSyncDataSource`) |
| Workers | `core:work` `FitnessSyncWorker` (hourly), `FitnessHistoryImportWorker` (unique, KEEP), `WorkManagerFitnessImportScheduler` |
| Domain | `EvaluateFitnessRulesUseCase`, `GetFitnessSummaryUseCase`, `FitnessNotificationTexts`; `ObserveRuleProgressUseCase` merges both areas; `CheckRuleNotificationsUseCase` refreshes per area |
| UI | `feature:fitness` (`FitnessScreen`, `ActivityDetailScreen`); Goals tabs and fitness editor (`RuleFitnessSection.kt`, `RuleForms.kt`); Settings `HealthConnectSection`; onboarding `HealthConnectPage`; `core:ui` `HealthConnectUi.kt` (permission request, settings and store intents, Apps / Categories switch); app `HealthPermissionsRationaleActivity`, tabs in `TopLevelDestination` |

Details decided while implementing:
- **Per-item import:** an item is imported only once its permission is granted; granting exercise later imports only
  the activities. Re-import in Settings clears the imported items and reads everything again (upserts).
- **Exercise minutes** of overlapping recordings: union of their intervals × their combined active share (pauses
  excluded proportionally). A session's own steps come from its app only.
- **Rate limits:** Health Connect reports an exceeded quota as an exception naming the rate limit or quota; it is
  mapped to `RateLimited`, the cursor stays and the worker retries with backoff.
- **No `connect-testing`:** it pins an alpha client, so the adapter is thin and untested on the JVM; everything above
  it is tested against a fake `HealthDataSource`.
- **Notification tap** opens the Goals tab on the notification's area (`RuleNotifier.EXTRA_OPEN_GOALS`).
- **Onboarding** offers Health Connect only on the first run, and only when it is available and not connected.
