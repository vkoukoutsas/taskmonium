# Feature: Fitness (steps and workouts from Health Connect)

- **Modules:** `core:healthconnect` (new, the only code that sees Health Connect), `feature:fitness` (new),
  `core:database`, `core:data`, `core:domain`, `core:work`, `feature:goals`, `feature:settings`, `feature:onboarding`
- **Backlog epic:** FIT
- **Decision:** [ADR-0015](../adr/0015-health-connect-fitness-source.md)
- **Status:** designed 2026-11-30, nothing implemented. Open decisions are at the end.

## Goal

Track steps and workouts next to screen time, with the same periods, goals and reminders. The app reads the data
that **Health Connect** already holds, merged from the phone, the watch and fitness apps. It never talks to a watch,
a fitness app or a step sensor directly, and it never writes to Health Connect.

The app gets two areas: **Screen time** (today's usage, categories, app detail) and **Fitness** (steps, distance,
calories, workouts). Goals are split the same way, on screen and in the code.

## What is tracked

| Metric | Health Connect source | Stored as | Shown as |
|--------|-----------------------|-----------|----------|
| Steps | `StepsRecord.COUNT_TOTAL` aggregate | per hour | `8,412 steps` |
| Distance | `DistanceRecord.DISTANCE_TOTAL` aggregate | per hour, metres | `6.1 km` |
| Active calories | `ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL` aggregate | per hour, kcal | `412 kcal` |
| Workouts | `ExerciseSessionRecord` (read, paged) | one row per session | list, count, minutes |
| Exercise minutes | computed from the sessions (overlaps merged, see below) | derived | `45m` |

Later candidates (FIT-17, each needs its own read permission): floors, total calories, heart rate during a workout,
sleep. They are out of the first version.

**Why aggregates for steps, distance and calories.** When the phone and the watch both count steps, Health Connect
holds both records. Its aggregate API removes the overlap using the app priority the user sets in Health Connect.
Summing raw records would count the same walk twice. The app never sums raw step, distance or calorie records.

**Why exercise minutes are computed, not aggregated.** The watch and a running app can each record the same run. The
app stores both sessions and computes minutes from the **union** of their time intervals, as the sessionizer does for
screen time. The list shows overlapping sessions once, with "Also recorded by Strava".

## Data model

### core:model (pure Kotlin)

```kotlin
enum class TrackingDomain { SCREEN_TIME, FITNESS }

data class FitnessHour(val startMillis: Long, val steps: Long?, val distanceMeters: Double?, val activeKcal: Double?)
// null = Health Connect has no data for this hour, which is not the same as 0

data class FitnessTotals(val steps: Long?, val distanceMeters: Double?, val activeKcal: Double?,
                         val exerciseMillis: Long, val workouts: Int, val daysWithData: Int)

data class ExerciseSession(val id: String, val start: Long, val end: Long, val kind: ExerciseKind,
                           val title: String?, val sourcePackage: String, val activeMillis: Long,
                           val distanceMeters: Double?, val activeKcal: Double?, val steps: Long?)

enum class ExerciseKind { WALKING, RUNNING, CYCLING, SWIMMING, HIKING, STRENGTH, YOGA, HIIT, SPORTS, OTHER }
```

`ExerciseKind` groups Health Connect's roughly 80 exercise types. The raw type is stored too, so the grouping can
change later without a new import.

### Database: schema v4 (one additive migration)

Version 4 is the next schema change. If GOAL-10 or DATA-06 lands first, this becomes v5. Either way it only adds
tables and columns. A JVM migration test covers it (`MigrationJvmTest`), plus a device test once the TRK-09 freeze
lifts.

```sql
CREATE TABLE fitness_hours (
  start_ms        INTEGER NOT NULL PRIMARY KEY,  -- UTC instant of the hour's start
  steps           INTEGER,                       -- NULL = no data
  distance_m      REAL,
  active_kcal     REAL,
  synced_at_ms    INTEGER NOT NULL
);

CREATE TABLE exercise_sessions (
  hc_id           TEXT NOT NULL PRIMARY KEY,     -- Health Connect record id
  start_ms        INTEGER NOT NULL,
  end_ms          INTEGER NOT NULL,
  zone_offset_s   INTEGER,                       -- the recording's offset, for "07:10 (London)"
  hc_type         INTEGER NOT NULL,              -- raw ExerciseSessionRecord type
  kind            TEXT NOT NULL,                 -- ExerciseKind
  title           TEXT,
  source_package  TEXT NOT NULL,                 -- data origin
  active_ms       INTEGER NOT NULL,              -- duration minus pauses (segments)
  distance_m      REAL,                          -- aggregate over the session, its own origin only
  active_kcal     REAL,
  steps           INTEGER,
  last_modified_ms INTEGER NOT NULL
);
CREATE INDEX index_exercise_sessions_start_ms ON exercise_sessions(start_ms);

ALTER TABLE usage_rules ADD COLUMN metric TEXT NOT NULL DEFAULT 'SCREEN_TIME';
ALTER TABLE usage_rules ADD COLUMN target_exercise_kind TEXT;  -- NULL = any exercise
```

**Hours, not days.** The store keeps hourly buckets keyed by the UTC instant. Days, weeks, months and years are sums
of the hours inside the period's `[from, to)` in the **viewing zone**, the rule RANGE-11 already applies to screen
time. One table then serves the hourly Day chart, every calendar period and travel. Five years are about 44,000 rows.
In zones with a 30- or 45-minute offset, a day edge can be off by part of an hour; this is accepted and documented.

`synced_at_ms` and the session's `last_modified_ms` say how fresh a row is. Settings and the import routine keep
their state in a new DataStore file, `health_sync` (below).

### Rules: one table for both domains

`usage_rules` stays the single rule table, so periods, active days, on/off, uid and notifications are shared
(FIT-12).

| Column | Screen-time rule | Fitness rule |
|--------|------------------|--------------|
| `metric` | `SCREEN_TIME` (default for all existing rules) | `STEPS`, `EXERCISE_MINUTES`, `WORKOUTS`, `DISTANCE`, `ACTIVE_KCAL` |
| `target_type` | `APP`, `CATEGORY`, `TOTAL` | `FITNESS` |
| `target_exercise_kind` | NULL | NULL = any exercise; else `RUNNING`… (for minutes, workouts, distance) |
| `minutes_per_day` | minutes for the period | the **amount** for the period in the metric's unit: steps, minutes, workouts, metres, kcal |
| `type` | LIMIT, MAX_GOAL, MIN_GOAL | MIN_GOAL first; MAX_GOAL possible later; LIMIT not offered |

The column name `minutes_per_day` stays (renaming it would mean another table rebuild). The entity maps it to
`amount`. In the model:

```kotlin
enum class RuleMetric(val domain: TrackingDomain) { SCREEN_TIME(..), STEPS(..), EXERCISE_MINUTES(..), WORKOUTS(..),
                                                    DISTANCE(..), ACTIVE_KCAL(..) }
sealed interface RuleTarget { ...; data class Fitness(val metric: RuleMetric, val kind: ExerciseKind?) : RuleTarget }
UsageRule(..., target, type, amount /* was targetMinutes */, ...)
val UsageRule.domain get() = target.domain
```

`UsageRule.problems()` checks the amount per metric and day of the period: steps 100–100,000, exercise minutes
1–1,440, workouts 1–10, distance 100 m–200 km, active kcal 10–10,000. A fitness rule can't be a LIMIT.

## Reading Health Connect: core:healthconnect

The same pattern as `core:usagestats`. Interfaces in the module, `internal` implementations, no Health Connect type
above it.

| Interface | Does |
|-----------|------|
| `HealthAvailability` | `status()`: Available, NotInstalled, UpdateRequired, Unsupported (`HealthConnectClient.getSdkStatus`); `features()`: history read and background read available? |
| `HealthPermissions` | the permission set, `granted()`, plus the request contract used by the UI (an Activity Result contract, so features don't see the client) |
| `HealthDataSource` | `hourly(from, to)` → `List<FitnessHour>` (`aggregateGroupByDuration`, 1 h); `sessions(from, to, pageToken)`; `sessionTotals(session)`; `oldestRecord(type)`; `changesToken()`, `changes(token)` |

Every call maps failures to one result type: `NoPermission`, `RateLimited(retryAfter)`, `Unavailable`,
`Failed(cause)`. Like ingestion, the app never treats a failed read as zero.

### Permissions

| Permission | Why | Without it |
|------------|-----|------------|
| `health.READ_STEPS`, `READ_DISTANCE`, `READ_ACTIVE_CALORIES_BURNED`, `READ_EXERCISE` | the four data types | that metric shows "Not connected" |
| `health.READ_HEALTH_DATA_HISTORY` | read data older than 30 days before the first grant | the import stops at that 30-day limit, and the UI says so |
| `health.READ_HEALTH_DATA_IN_BACKGROUND` | hourly sync and fitness reminders from WorkManager | sync runs only while the app is open; fitness reminders are off and the Goals tab explains why |

Also required by Health Connect, otherwise the permission dialog does not open at all:
- an activity for `androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE` (Android 13 and lower) and an `activity-alias`
  for `android.intent.action.VIEW_PERMISSION_USAGE` with category `android.intent.category.HEALTH_PERMISSIONS`
  (Android 14+). Both show the privacy text: read only, stays on the phone, no internet.
- `<queries>` for `com.google.android.apps.healthdata` (Android 12–13, where Health Connect is an app; minSdk is 31).
- For any Play release: the Health Connect declaration form and a privacy policy (REL-05/07). Sideloaded and
  internal builds work without them.

On the Pixel 8 Pro (Android 14+), Health Connect is part of the system. History and background reading are optional
features: the app checks `features()` and shows the toggles only when they exist.

## Sync

`HealthConnectSync` in `core:data`, a `@Singleton` with a `Mutex`, like `UsageIngestor`. It is the only writer of the
fitness tables. All screens read from Room.

### 1. Historic import: from today back to the oldest data (FIT-06)

A one-time, resumable WorkManager job, `FitnessHistoryImportWorker` (unique work, KEEP). It runs when Health Connect is
first connected and again from Settings → Re-import.

1. **Find the oldest record.** For steps, distance, calories and exercise: read one record, ascending, from the
   earliest possible time (`pageSize = 1`). The earliest result is the **floor**. Without the history permission,
   Health Connect itself stops at 30 days before the first grant; the floor shows that.
2. **Import newest first,** in **7-day chunks** from today back to the floor. Recent weeks show up within seconds;
   older years fill in behind.
   - Hours: one `aggregateGroupByDuration` call (168 buckets, all three metrics) per chunk, upserted by `start_ms`.
   - Sessions: `readRecords` for the chunk, paged; each new session gets its totals (distance, calories, steps over
     its time range, its own source only). Upserted by `hc_id`.
3. **Save the cursor after every chunk** in `health_sync`: `importCursorDay`, `importFloorDay`, `importStartedAt`,
   chunks done. If the worker is stopped (Doze, reboot, rate limit), the next run continues from the cursor. Upserts
   make a repeated chunk harmless.
4. **Rate limits:** Health Connect limits reads, more strictly in the background. Between chunks the worker waits a
   little (e.g. 250 ms). On `RateLimited` it saves the cursor and returns `Result.retry()` with backoff.
5. **Finish:** at the floor, set `importDone = true` and record the oldest imported day. If the floor probe fails,
   the worker walks back until 12 consecutive empty chunks (about 3 months), with a hard stop at 2010-01-01.
6. **Before anything else, get a Changes token** (step 0), so edits made in Health Connect during a long import are
   picked up by the incremental sync afterwards.

Progress = days imported ÷ (today − floor). Settings and the Fitness screen show "Importing history… back to
March 2023 · 64 %". Until it finishes, older periods say "Still importing" rather than "No data".

Rough cost on five years of data: about 260 aggregate calls plus one read per week with workouts. That is minutes of
work in the foreground and probably around an hour in the background because of the stricter limits; the worker is
built to be interrupted.

### 2. Incremental sync (FIT-07)

`FitnessSyncWorker`, hourly (like ingestion), plus on resume of the Fitness and Goals tabs and before every fitness
reminder check.

1. `getChanges(token)` until `hasMore` is false.
   - Upserted step, distance or calorie record → mark the hours it covers as **dirty**.
   - Upserted session → re-read that session and its totals; mark its hours dirty.
   - Deleted record → Health Connect only gives the id. A session id → delete the row. Any other id → mark the
     **last 7 days** dirty (raw step records aren't stored, so their time isn't known).
2. Re-aggregate the dirty hours, grouped into as few calls as possible. Save the new token **after** the writes.
3. **Token expired** (Health Connect keeps changes for about 30 days) or invalid → re-aggregate the last 30 days,
   re-read their sessions, take a new token. Older data is kept as imported.
4. **Safety net:** each sync also re-aggregates today and yesterday. Watches upload late, and this is cheap.

### 3. Disconnect and re-import (FIT-11)

- **Re-import history:** clears the cursor and runs step 1 again over existing rows (upsert, no delete first).
- **Disconnect:** revokes the app's Health Connect permissions, stops the workers and asks: **Keep imported data**
  (default; it stays visible and marked "Not connected since 12 Dec") or **Delete imported fitness data** (deletes
  the two tables and `health_sync`; fitness goals are paused, not deleted).
- **Permission revoked outside the app:** the next read gets `NoPermission`. Data and goals stay, sync stops, the
  Fitness tab shows "Reconnect".

## Domain (core:domain)

| Use case | Does |
|----------|------|
| `GetFitnessSummaryUseCase(period, clock)` | totals, daily average over elapsed days (RANGE-12 rule), change vs previous period, chart buckets (hour / day / month) for a `UsagePeriod`, days with data |
| `ObserveExerciseSessionsUseCase(period)` | sessions in the period, overlaps grouped |
| `EvaluateFitnessRulesUseCase(rules, clock)` | progress of fitness rules over each rule's window (same `RulePeriod.windowFor`) |
| `ObserveRuleProgressUseCase` | becomes a merge of the two evaluators; each item carries its `TrackingDomain` |
| `CheckRuleNotificationsUseCase` | refreshes **only the domains that have enabled rules**; a failed screen-time refresh silences only screen-time notifications, a failed Health Connect sync only fitness ones |

`RuleProgress` changes from minutes to amounts: `used: Long` and `target: Long` in the metric's unit, plus the
metric. Screen time keeps milliseconds inside and minutes in the rule. `RuleTexts` gets `Amounts.format(metric, n)`:
"8,412 steps", "6.1 km", "45m", "412 kcal", "3 workouts". The distance unit follows the locale (km or mi).

## Goals for fitness

The same rule features as screen time: periods (every day, each week, each month, custom dates), active days, on/off.
Examples:

| Goal | Rule |
|------|------|
| 8,000 steps a day | `STEPS`, MIN_GOAL, 8000, daily |
| 70,000 steps a week, so a lazy Sunday is fine | `STEPS`, MIN_GOAL, 70000, weekly |
| 150 minutes of exercise a week (WHO guideline) | `EXERCISE_MINUTES`, any kind, 150, weekly |
| 3 runs a week | `WORKOUTS`, RUNNING, 3, weekly |
| 100 km cycling in May | `DISTANCE`, CYCLING, 100,000 m, custom dates |
| 400 active kcal on weekdays | `ACTIVE_KCAL`, 400, daily, Mon–Fri |

Statuses: ON_TRACK → REACHED. A fitness rule without data for today shows "No data yet" (not "0 steps") until Health
Connect has at least one record for the day.

## Notifications for fitness (FIT-14)

Same planner and the same once-per-key log as screen time (`uid|remind|day`, `uid|reached|windowStart`). Only goals,
no limits. A separate channel, **"Fitness reminders"**, so either domain can be muted in Android settings.

| When | Text |
|------|------|
| Daily reminder, goal not reached: once a day at a random time 10:30–18:30, fixed per rule and day, sendable until 19:30 (as GOAL-08) | see below |
| Goal reached: once per window, only if "Celebrate reached goals" is on (default on for fitness) | "Goal reached: 8,000 steps" / "8,412 steps today. Nice walk." |

Reminder texts by state:

| State | Title / text |
|-------|--------------|
| Steps, under 10 % of the goal | "Time for a walk" / "Only 640 steps so far. Your goal is 8,000 today." |
| Steps, in progress | "Steps: 4,210 of 8,000" / "3,790 to go, about 40 minutes of walking." (estimate: 100 steps a minute) |
| Exercise, not started | "Time to move" / "No exercise yet today. Your goal is 30m." |
| Exercise, in progress | "Exercise: 20m of 45m" / "Only 25m left to reach today's goal." |
| Workouts, weekly | "2 of 3 runs this week" / "One more to go, 3 days left." |
| Longer periods | add the pace, as screen time does: "about 9,000 steps a day for 4 days" |

**Freshness rules.** Before the reminder check, run an incremental sync. Send nothing if it fails or the background
permission is missing. Watches upload late, so "not started" is only sent when the last successful sync is under
30 minutes old, and the text says what Health Connect shows ("No exercise in Health Connect yet today") rather than
claiming the user did nothing.

## UI and navigation

### Two areas in the bottom bar (FIT-10)

```
 ┌───────────────────────────────────────────────┐
 │  [Screen time]   [Fitness]   [Goals]  [Settings] │
 └───────────────────────────────────────────────┘
```

- **Screen time** is the current Today tab, renamed. Categories move inside it as a second view:
  a segmented control under the title, "Apps | Categories". App Detail and Category Detail open from there as now.
- **Fitness** is the new tab.
- **Goals** has a top tab row "Screen time | Fitness" (below).
- **Settings** gets a Health Connect section.
- Four destinations, so the bar stays readable on the Pixel 8 Pro. Back from any tab returns to Screen time.
- If the user turns Fitness off in Settings ("Show fitness"), the Fitness tab and the Goals fitness tab disappear and
  nothing reads Health Connect.

### Fitness tab (FIT-08)

```
 Fitness                                       ⟳
 [24h 48h 7d Day Week Month Year]
   ◀  Week 49 · 30 Nov – 6 Dec  ▶
 [Steps] [Distance] [Calories] [Exercise]         ← metric chips
 54,210 steps        avg 7,744 / day   ▲ 12 %
 ▁▃▅█▂▆▄  (daily bars; hourly on Day)
 Goals this week
   ● 8,000 steps a day        Today 4,210 / 8,000
   ● 150 min exercise         95 / 150 · about 28m a day
 Workouts
   🏃 Run · Tue 07:10 · 42m · 7.1 km · 410 kcal    ›
   🚴 Ride · Sat 10:00 · 1h 35m · 38 km             ›
 Updated 10:42 · from Fit, Pixel Watch
```

- The same range selector, labels and navigation as Screen time (`UsagePeriod`, RANGE-01–09), so periods mean the
  same everywhere.
- Metric chips switch the hero number and chart. "Exercise" shows minutes per bucket and the workout count.
- The goals strip lists fitness rules active in the period. Tap → editor.
- Workout list for the period, overlaps grouped ("Also recorded by Strava"). Tap → **Workout detail** (FIT-09):
  type, time and duration, active time, distance, pace or speed, calories, steps, source app, plus "Open in" the source
  app when it has a launch intent.
- The status line at the bottom has the same states as screen time (TRK-13): updated time, sources, Retry on failure.

States, in order of precedence:

| State | Shows |
|-------|-------|
| Fitness off | (tab hidden) |
| Health Connect not installed or needs an update (Android 12–13) | explainer + "Get Health Connect" / "Update" |
| Not connected | what's read and why, privacy line, "Connect Health Connect" → permission dialog |
| Connected, some metrics denied | those chips say "Not allowed" + "Allow" |
| Importing history | progress card; recent data already shown; older periods say "Still importing" |
| No data for the period | "No steps in Health Connect for this week" (not 0) |
| Background access off | small note: "Updates when you open the app. Allow background access for hourly updates and reminders." |
| Ready | as above |

### Goals tab split (FIT-13)

```
 Goals
 [ Screen time | Fitness ]            ← PrimaryTabRow, remembered
 2 of 3 limits respected · 1 of 2 goals reached     (screen time)
 1 of 2 goals reached · 4,210 steps today           (fitness)
 sections...                                    [ + Add ]
```

- **Screen time:** exactly today's tab (summary, Limits / Goals / Not active today / Paused, access and stale banners).
- **Fitness:** summary, sections **Goals / Not active today / Paused** (no limits), Health Connect banners
  (not connected, background off, sync failed, importing).
- **Add** opens the editor of the visible domain. A notification tap opens the right tab.
- Shared pieces stay in `core:ui`: progress row, period section, day chips, status colors. Each domain has its own
  editor flow:

| Step | Screen-time editor (today) | Fitness editor |
|------|----------------------------|----------------|
| What | an app / a category / all screen time | Steps · Exercise time · Workouts · Distance · Active calories |
| Kind | — | Any exercise or a kind (Running, Walking, Cycling…) for exercise time, workouts and distance |
| Type | At least / Limit / Stay under | At least (only option in v1, so the control is hidden) |
| Amount | minutes, presets 15/30/60/120 | unit-aware: steps 5k/8k/10k/12k; minutes 20/30/45/60 (week: 150); workouts 1/2/3/5; km 5/10/20; kcal 300/500 |
| Period, days, on/off | shared | shared |

### Screen time Today and App Detail

Unchanged, apart from the rename. The Today summary card stays screen-time only. A combined "Overview" home with both
domains is a later option (FIT-18), not part of the first version.

### Onboarding (FIT-10)

Usage access stays the first step. After it comes an optional page: "Also track steps and workouts? Taskmonium can
read them from Health Connect." Buttons **Connect** and **Not now**. "Not now" leaves the Fitness tab in its Not
connected state.

### Settings → Health Connect (FIT-11)

| Row | Content |
|-----|---------|
| Status | Connected / Not connected / Needs update, with the action |
| Data read | Steps, Distance, Active calories, Exercise, each allowed or not → "Manage in Health Connect" |
| Past data | "Read all past data": allowed / off (explains the 30-day limit) |
| Background | "Hourly updates and reminders": allowed / off |
| History | "Imported back to 14 Mar 2023" or progress; **Re-import history** |
| Sync | last successful sync, Retry |
| Show fitness | switch that hides the Fitness tab and stops reading |
| Disconnect | revoke and choose Keep or Delete imported data |

## Navigation

- New top-level route `FitnessRoute`, and `WorkoutDetailRoute(hcId)`.
- `GoalsRoute(domain: TrackingDomain = SCREEN_TIME)`; `RuleEditorRoute` gains `domain` and an optional `metric`.
- `feature:fitness` exposes `fitnessScreen(onWorkout, onEditRule, onAddGoal)`. `AppNavHost` wires it to
  `feature:goals`; feature modules still don't depend on each other.

## Privacy and backup

- Everything stays on the phone. No INTERNET permission, no account (ADR-0004).
- Read only. The app never writes, edits or deletes data in Health Connect.
- Health data is more sensitive than app usage. The privacy text (onboarding, rationale activity, Settings) says what
  is read, that it stays on the phone, and how to delete it (Disconnect → Delete).
- The fitness tables are in the same database, so Android backup copies them (DATA-17). Open decision: exclude them,
  since they can be re-imported from Health Connect.
- Export (DATA epic): a later format version adds `fitness_hours` and `exercise_sessions` files (FIT-16).

## Edge cases

- **Two sources for the same steps:** Health Connect's aggregate handles it, using the app priority in Health
  Connect settings. The app shows the sources and links to that setting.
- **The same workout from two apps:** stored twice, minutes computed from the union, listed once.
- **Late watch upload:** the Changes API and the today/yesterday re-aggregation catch it; reminders check freshness.
- **Data edited or deleted in Health Connect:** sessions are deleted by id; other deletions re-aggregate 7 days.
- **Manual entries** (`RecordingMethod.MANUAL_ENTRY`): counted, as Health Connect counts them. The workout list
  marks them "Added manually".
- **Travel and DST:** hours are UTC instants, so periods follow the viewing zone like screen time; workout times show
  the recorded offset when it differs ("07:10 London time").
- **Health Connect data auto-delete:** if the user lets Health Connect delete old data, the app keeps what it already
  imported. Re-import doesn't delete rows Health Connect no longer has, except through the Changes API.
- **Permission revoked mid-import:** the worker stops with the cursor saved and resumes after reconnecting.
- **Rate limit:** retry with backoff; the UI shows "Importing… paused, continues later" instead of an error.
- **Phone without Health Connect** (work profile, unsupported device): the Fitness tab explains it and offers to
  hide fitness.

## Test plan

- **JVM, `core:healthconnect`:** adapter tests with the `connect-testing` fake client: permission mapping, paging,
  failure mapping. Aggregation stubs where the fake needs them.
- **JVM, `core:data`:** `HealthConnectSync` against a fake `HealthDataSource`: import newest first, resume after
  interruption, floor and empty-chunk stop, rate-limit retry, idempotent re-import, changes (upsert, session delete,
  other delete → 7 days), expired token → 30 days, revoked permission.
- **JVM, Room on Robolectric:** fitness DAO (period sums across DST, a 30-minute-offset zone, null vs 0), migration
  v3 → v4 in `MigrationJvmTest` with populated rules (existing rules become `SCREEN_TIME`).
- **JVM, domain:** fitness evaluator (daily, weekly, custom; workout count by kind; union of overlapping sessions),
  planner texts for each state, per-domain refresh gating in `CheckRuleNotificationsUseCase`.
- **ViewModels:** Fitness (each state in the table), Goals split (tab memory, deep link), fitness editor validation.
- **On the Pixel 8 Pro (FIT-15, after the TRK-09 freeze where instrumentation is involved):** compare a week of
  daily steps, distance and workouts with the Fit app and the watch app; measure import time for the full history;
  check reminders arrive after a late watch upload.

## Open decisions

1. **Metrics in v1:** steps, distance, active calories and workouts (proposed). Add sleep, heart rate or floors?
2. **Exercise kinds as "categories":** use the fixed groups above (proposed), or let the user group kinds like app
   categories?
3. **Reminder window for fitness:** same 10:30–18:30 (proposed for v1), or its own window (e.g. 16:00–20:00 for
   steps) as a setting?
4. **Disconnect default:** keep imported data (proposed) or delete it?
5. **Android backup:** keep the fitness tables in the backup (proposed, simpler) or exclude them since they can be
   re-imported?
6. **Tabs:** Categories inside Screen time with four tabs (proposed), or five tabs with Categories kept separate?
