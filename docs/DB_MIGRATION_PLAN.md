# Database migration plan (schema 6 → 8, plus the sensitive database)

Status: **proposed 2026-12-06, owner decisions recorded 2026-12-06**. Step 1 (v7, HCD-01) is implemented with the
sync engine (HCD-02/03); JVM migration tests pass, the instrumented one waits for the freeze. Steps 1b and 2: no code
yet. Tickets: HCD (all Health Connect
data), GOAL-10/18/19/20 (stored results), CMB (combined and repeat-count goals), ACH (achievements, goal groups) in
[BACKLOG.md](BACKLOG.md).
Rules for every step (AGENTS.md): additive migrations only, never destructive; schema JSON exported; a populated
`MigrationJvmTest` per step and from v1; the instrumented `MigrationTest` written now and run once the TRK-09 freeze
ends (not before 2026-12-07). Usage history, imported fitness data, rules and entries must survive every step.

Version numbers are provisional: whichever bundle lands first takes v7. Each step is one Room version with one
`MIGRATION_n_n+1`; an install on v6 migrates through every step in order.

| Step | Database | Version | Content | Risk |
|------|----------|---------|---------|------|
| 1 | `taskmonium.db` | v7 | Health data: records and values, sleep, exercise details and routes; new columns on `activity_sessions` | Low: `CREATE TABLE` and `ADD COLUMN` only |
| 1b | `health_sensitive.db` (new) | v1 | Cycle tracking and sexual activity, kept out of Android backup (H4) | None: a new file; export of its schema from v1 |
| 2a | `taskmonium.db` | v10 (done, 2026-12-07) | Combined goals first: `usage_rules.part_only` and table `rule_parts(combined_uid, part_uid, position)` with cascading FKs to `usage_rules.uid` (`MIGRATION_9_10`, CMB-01) | Low: `ADD COLUMN` with a default and `CREATE TABLE` |
| 2b | `taskmonium.db` | v11 (done, 2026-12-07) | Stored results: table `rule_results` (amount/target INTEGER in base units, A-GOAL-1) and `usage_rules.repeat_unit`, `repeat_count`, `created_at_ms` (`MIGRATION_10_11`, GOAL-10); the backfill is `FinalizeRuleResultsUseCase` | Low: nullable `ADD COLUMN` and `CREATE TABLE` |
| 2c | `taskmonium.db` | v12 (done, 2026-12-07) | Achievements and goal groups: tables `achievements` (unique on kind, rule_uid, scope, scope_ref, threshold; '' for none, A-ACH-1), `goal_groups` and `goal_group_members` (FKs cascading to `goal_groups.uid` and `usage_rules.uid`) (`MIGRATION_11_12`, ACH-01, ACH-07) | Low: `CREATE TABLE` only |
| 2d | `taskmonium.db` | v13 (done, 2026-12-07) | Do-not-track: `tracking_policies` (package, mode, effective_ms, counted_until_ms) and `retained_daily_totals` (package, day; index on day) (`MIGRATION_12_13`, DNT-01) | Low: `CREATE TABLE` only |
| 2e | `taskmonium.db` | v14 (done, 2026-12-07) | Unlocks: `unlock_events` (at_ms primary key) (`MIGRATION_13_14`, TRK-06) | Low: `CREATE TABLE` only |
| 2f | `taskmonium.db` | v15 (done, 2026-12-07) | Hidden activity sessions: `hidden_activity_sessions` (hc_id primary key, hidden_at_ms) (`MIGRATION_14_15`, FIT-19) | Low: `CREATE TABLE` only |
| 2 | `taskmonium.db` | v8 (now v12+) | Goals: combined parts, repeat counts, `created_at`, stored results, achievements, goal groups | Low: new tables and nullable/defaulted columns; the backfill is app code, not SQL |

Decisions used (2026-12-06): H1 no raw samples (summaries only); H2 GPS routes stored when available; H3 no medical
records; H4 cycle tracking and sexual activity out of backup; H5 deletions in Health Connect are marked and hidden,
rows kept; C1–C13 (combined goals, repeat counts, stored results) and A1–A7 (achievements) as in BACKLOG.md.

---

## Step 1 · v7 Health data (HCD-01)

### Where each Health Connect type goes

| Shape | Table | Health Connect types |
|-------|-------|----------------------|
| **A. Hourly aggregate** (deduplicated across apps by Health Connect's aggregate API) | `fitness_hourly` (exists, unchanged) | Steps, distance, active calories, total calories, basal calories, floors, elevation gained, wheelchair pushes, hydration, exercise duration, sleep duration, mindfulness duration; heart rate, resting heart rate, speed, power, step cadence, cycling cadence as avg/min/max/count; nutrition totals (energy, protein, fat, carbs, sugar, fibre, sodium, caffeine…) |
| **B. Record with values** (one row per record, fields in a long layout) | `health_records`, `health_record_values` (new) | Weight, height, body fat, lean mass, bone mass, body water, BMR, blood pressure, blood glucose, oxygen saturation, respiratory rate, resting heart rate, heart-rate variability, body temperature, basal body temperature, skin temperature, VO2 max, nutrition entries, hydration entries, mindfulness sessions, activity intensity, planned exercise (payload); series records (heart rate, speed, power, cadences) as a **summary only**: avg/min/max/count per record (H1) |
| **D. Exercise** | `activity_sessions` (+columns), `activity_session_values` (exists), `exercise_segments`, `exercise_laps`, `exercise_route_points` (new) | Sessions of every exercise type (about 80), segments, laps, GPS route (H2); per-session distance, calories, heart rate avg/max, elevation, speed, power, cadence |
| **E. Sleep** | `sleep_sessions`, `sleep_stages` (new) | Sleep sessions with title and notes; stages awake, light, deep, REM, out of bed, sleeping, awake in bed, unknown |
| **S. Sensitive** (step 1b, separate file) | `sensitive_records`, `sensitive_record_values` | Menstruation period and flow, intermenstrual bleeding, cervical mucus, ovulation test, sexual activity |

Not stored: raw series samples (H1), medical records (H3). Walking and hiking keep being imported (W1).

Why not one table per type: about 40 types would mean a migration for every type added later. Shapes A and B keep
FIT-03's "a new key needs no migration" promise. Sleep and exercise get their own tables because their child
intervals (stages, segments, laps, route) are used directly by queries, goals and charts.

### New tables (all `CREATE TABLE`)

```sql
-- B. One Health Connect record (instant: end_ms = start_ms). Never deleted by a sync (H5).
CREATE TABLE health_records (
  hc_id TEXT PRIMARY KEY NOT NULL,          -- Health Connect record id
  record_type TEXT NOT NULL,                -- key, e.g. 'weight', 'blood_pressure', 'nutrition', 'heart_rate'
  start_ms INTEGER NOT NULL, end_ms INTEGER NOT NULL,
  start_zone_offset_s INTEGER, end_zone_offset_s INTEGER,
  source_package TEXT NOT NULL, recording_method INTEGER, device_type INTEGER,
  title TEXT, notes TEXT,
  payload TEXT,                             -- JSON only for nested data (planned exercise blocks); NULL otherwise
  last_modified_ms INTEGER NOT NULL, synced_at_ms INTEGER NOT NULL,
  deleted_in_hc_ms INTEGER                  -- H5: deleted in Health Connect; kept, hidden everywhere
);
CREATE INDEX index_health_records_type_start ON health_records(record_type, start_ms);

CREATE TABLE health_record_values (
  record_id TEXT NOT NULL REFERENCES health_records(hc_id) ON DELETE CASCADE,
  field TEXT NOT NULL,                      -- 'kg', 'systolic_mmhg', 'body_position', 'protein_g', 'bpm_avg'…
  num_value REAL, text_value TEXT,          -- exactly one is set; enums as their Health Connect int
  PRIMARY KEY (record_id, field)
);

-- E. Sleep
CREATE TABLE sleep_sessions (
  hc_id TEXT PRIMARY KEY NOT NULL,
  start_ms INTEGER NOT NULL, end_ms INTEGER NOT NULL,
  start_zone_offset_s INTEGER, end_zone_offset_s INTEGER,
  title TEXT, notes TEXT,
  source_package TEXT NOT NULL, recording_method INTEGER, device_type INTEGER,
  last_modified_ms INTEGER NOT NULL, synced_at_ms INTEGER NOT NULL, deleted_in_hc_ms INTEGER
);
CREATE INDEX index_sleep_sessions_end ON sleep_sessions(end_ms);   -- a night belongs to the day it ends (HCD-06)
CREATE TABLE sleep_stages (
  session_id TEXT NOT NULL REFERENCES sleep_sessions(hc_id) ON DELETE CASCADE,
  start_ms INTEGER NOT NULL, end_ms INTEGER NOT NULL, stage INTEGER NOT NULL,
  PRIMARY KEY (session_id, start_ms)
);

-- D. Exercise details
CREATE TABLE exercise_segments (
  session_id TEXT NOT NULL REFERENCES activity_sessions(hc_id) ON DELETE CASCADE,
  start_ms INTEGER NOT NULL, end_ms INTEGER NOT NULL, segment_type INTEGER NOT NULL, repetitions INTEGER NOT NULL,
  PRIMARY KEY (session_id, start_ms, segment_type)
);
CREATE TABLE exercise_laps (
  session_id TEXT NOT NULL REFERENCES activity_sessions(hc_id) ON DELETE CASCADE,
  start_ms INTEGER NOT NULL, end_ms INTEGER NOT NULL, length_m REAL,
  PRIMARY KEY (session_id, start_ms)
);
CREATE TABLE exercise_route_points (          -- H2: precise location, in Android backup
  session_id TEXT NOT NULL REFERENCES activity_sessions(hc_id) ON DELETE CASCADE,
  time_ms INTEGER NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL,
  altitude_m REAL, horizontal_accuracy_m REAL, vertical_accuracy_m REAL,
  PRIMARY KEY (session_id, time_ms)
);
```

### New columns on `activity_sessions` (`ALTER TABLE … ADD COLUMN`)

`end_zone_offset_s INTEGER`, `notes TEXT`, `device_type INTEGER`, `has_route INTEGER NOT NULL DEFAULT 0`,
`planned_session_id TEXT`, `deleted_in_hc_ms INTEGER`. Existing rows keep their values; `activity` stays TEXT, so every
exercise type gets a key (`running`, `swimming_pool`, …) with no further change. `hc_type` is already stored, so the
mapping can change without a re-import.

### Existing data

Nothing is rewritten. Steps, walks and rides stay as they are. New types are imported by the existing "new items get
their history" mechanism (FIT-06), one item key per type (`metric:distance`, `record:weight`, `sleep`,
`exercise:running`…). Old sessions gain their new per-session values through that import.

### Tests (HCD-01)

- `MigrationJvmTest` 6→7: populated v6 (usage sessions with `is_start`, rules of every domain, goal entries, fitness
  hours, sessions with values). After: all rows identical, new tables empty, new columns defaulted, FKs cascade.
- 1→7 through every step. Instrumented `MigrationTest` 6→7 written now, run after the freeze. `7.json` committed.

---

## Step 1b · `health_sensitive.db` v1 (HCD-09, H4)

**Status 2026-12-06: done** (`SensitiveHealthDatabase`, `SensitiveRecordDao`, schema `1.json` committed with the
code; JVM DAO tests pass; an instrumented open test waits for the freeze).

A second Room database in `core:database` (own `@Database`, own schema folder, own DAO), same shape B layout:

```sql
CREATE TABLE sensitive_records (            -- health_records' columns without title, notes, payload
  hc_id TEXT PRIMARY KEY NOT NULL, record_type TEXT NOT NULL,
  start_ms INTEGER NOT NULL, end_ms INTEGER NOT NULL, start_zone_offset_s INTEGER, end_zone_offset_s INTEGER,
  source_package TEXT NOT NULL, recording_method INTEGER, device_type INTEGER,
  last_modified_ms INTEGER NOT NULL, synced_at_ms INTEGER NOT NULL, deleted_in_hc_ms INTEGER
);
CREATE INDEX index_sensitive_records_record_type_start_ms ON sensitive_records(record_type, start_ms);
CREATE TABLE sensitive_record_values (
  record_id TEXT NOT NULL REFERENCES sensitive_records(hc_id) ON DELETE CASCADE,
  field TEXT NOT NULL, num_value REAL, text_value TEXT, PRIMARY KEY (record_id, field)
);
```

- `backup_rules.xml` and `data_extraction_rules.xml` exclude `health_sensitive.db` (and its `-wal`/`-shm`) from cloud
  backup and device transfer, while the main database stays included. A JVM test parses both XML files.
- After a restore on a new phone the file is missing; the sync sees its items as not imported and reads them again
  from Health Connect (if Health Connect itself restored them).
- No damaged-database recovery or pre-upgrade copies for this file (decided 2026-12-06): Health Connect is the
  source, so a lost or damaged file is read again, and no extra copies of this data exist on the phone.
  Backup files the user saves (D-2) are `VACUUM INTO` of the main database only.
- Its own migrations from v1 follow the same rules as the main database.

---

## Step 2 · v8 Goals: combined, repeat counts, stored results, achievements, groups

### Columns on `usage_rules` (`ADD COLUMN`, nullable or defaulted)

| Column | Meaning |
|--------|---------|
| `repeat_unit TEXT` | NULL = normal goal. `DAY` or `WEEK`: the goal counts units met inside its period (C5) |
| `repeat_count INTEGER` | N: "on 5 days" / "in 3 weeks"; the amount in `minutes_per_day` applies to each unit |
| `part_only INTEGER NOT NULL DEFAULT 0` | 1 = a part made inside a combined goal; no own tile, reminder or achievement |
| `created_at_ms INTEGER` | when the rule was made; NULL for rules from before v8 (the backfill covers all history, C12) |

`period_type` gains `YEAR` (a value, not a column). A combined goal is `target_type = 'COMBINED'` and uses ONCE (today
or a chosen date) and DAY/WEEK/MONTH/CUSTOM/YEAR periods (C2); it lives on the new Combined tab (C9). Weeks crossing a
month or year count in the one they end in (C10); a week is met when its weekly amount is reached (C11).

### New tables

```sql
-- CMB: parts are other rules, linked live (C3). Parts are measured over the combined goal's window (C8).
CREATE TABLE rule_parts (
  combined_uid TEXT NOT NULL REFERENCES usage_rules(uid) ON DELETE CASCADE,
  part_uid TEXT NOT NULL REFERENCES usage_rules(uid) ON DELETE CASCADE,
  position INTEGER NOT NULL,
  PRIMARY KEY (combined_uid, part_uid)
);
CREATE INDEX index_rule_parts_part ON rule_parts(part_uid);

-- GOAL-10: one result per rule and window, written once final (C13), never recomputed (C6).
CREATE TABLE rule_results (
  rule_uid TEXT NOT NULL,                   -- no FK: results outlive a deleted rule
  unit TEXT NOT NULL,                       -- 'PERIOD' (the rule's own window), 'DAY' or 'WEEK' (repeat units, parts)
  window_start_day INTEGER NOT NULL, window_end_day INTEGER NOT NULL,   -- local epoch days, inclusive
  status TEXT NOT NULL,                     -- MET, NOT_MET, RESPECTED, OVER, NO_DATA, PAUSED, INACTIVE
  amount REAL, target REAL,                 -- in the metric's unit; NULL when NO_DATA
  met_by_part_uid TEXT,                     -- combined goals: which part made it
  definition TEXT NOT NULL,                 -- JSON snapshot: type, metric, target, amount, days, parts, zone
  source TEXT NOT NULL,                     -- FINAL, BACKFILL, RECALC
  computed_at_ms INTEGER NOT NULL,
  PRIMARY KEY (rule_uid, unit, window_start_day)
);
CREATE INDEX index_rule_results_day ON rule_results(window_end_day);

-- ACH-01: permanent once earned (A1).
CREATE TABLE achievements (
  uid TEXT PRIMARY KEY NOT NULL,
  kind TEXT NOT NULL,                       -- COMPLETIONS, PERFECT_DAYS, PERFECT_WEEKS, PERFECT_MONTHS, PERFECT_RUN, STREAK
  rule_uid TEXT, rule_name TEXT,            -- name copied so a deleted goal still reads well
  scope TEXT NOT NULL,                      -- RULE, SCREEN_TIME, FITNESS, PERSONAL, COMBINED, CATEGORY, GROUP, TOTAL
  scope_ref TEXT,                           -- category id or group uid for CATEGORY / GROUP; NULL otherwise
  scope_name TEXT,                          -- copied name of the category or group
  threshold INTEGER NOT NULL,
  earned_day INTEGER NOT NULL, earned_at_ms INTEGER NOT NULL,
  source TEXT NOT NULL                      -- LIVE, BACKFILL, RECALC
);
CREATE UNIQUE INDEX index_achievements_key ON achievements(kind, rule_uid, scope, scope_ref, threshold);

-- ACH-07: user-made goal groups (A5)
CREATE TABLE goal_groups (
  uid TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, icon TEXT, created_at_ms INTEGER NOT NULL
);
CREATE TABLE goal_group_members (
  group_uid TEXT NOT NULL REFERENCES goal_groups(uid) ON DELETE CASCADE,
  rule_uid TEXT NOT NULL REFERENCES usage_rules(uid) ON DELETE CASCADE,
  PRIMARY KEY (group_uid, rule_uid)
);
CREATE INDEX index_goal_group_members_rule ON goal_group_members(rule_uid);
```

Note on the unique index: SQLite treats NULLs as distinct, so `rule_uid`/`scope_ref` NULL rows would not collide. The
DAO inserts with a lookup on `COALESCE(rule_uid, '')`/`COALESCE(scope_ref, '')`, or the index is built on those
expressions; the JVM test covers a double earn.

### Backfill and recalculation (app code, not SQL)

1. **Migration** creates empty tables; it does no evaluation (a migration must be fast and cannot read Health
   Connect).
2. **One-time backfill** (GOAL-18) runs on the phone after the update while the app is open, with a progress line
   ("Working out your goal history… 40 %"): every closed window from the first day with data to yesterday (C12), from
   stored usage, fitness and entries with today's definitions, `source = BACKFILL`; resumable by a cursor in DataStore;
   then achievements are earned from those results with their real earned day (A4) and one summary notification. Runs
   once; a DataStore flag records completion.
3. **Normal behaviour** (GOAL-10/20): a day is written at the end of the next local day (C13), weeks, months and years at
   the end of the day after their last day, and never computed again. History, streaks, repeat counts, achievements
   and perfect periods read only `rule_results`; only open windows are evaluated live.
4. **Settings › Data & backup › "Recalculate goal history"** (GOAL-19): confirmation that current goal settings are
   applied to the past; replaces stored results in batches (`source = RECALC`); may earn new achievements, never
   removes one (A1).

### Tests (v8)

`MigrationJvmTest` 7→8 and 1→8 with populated rules of every domain (new columns NULL/0, rules unchanged); instrumented
7→8 after the freeze; backfill unit tests (DST, zone change, paused days, deleted rule, combined goal with a part that
has no data, resume after kill); recalculation idempotent; achievements never removed.

---

## Cross-cutting

- **Backup.** The main database (including GPS routes, H2) stays in Android backup; the sensitive database is excluded
  (step 1b). Privacy policy, rationale screen and PLAY_DECLARATIONS say both.
- **Export format (DATA epic).** Health tables join the next export version; the sensitive database only on opt-in
  (proposal, HCD-16).
- **Size.** Without raw samples (H1), years of data stay in the tens of MB. Routes add about one row per second of a
  recorded workout; measured in HCD-15.
- **Deletions in Health Connect (H5, HCD-13).** Records and sessions get `deleted_in_hc_ms` and are hidden; rows kept.
  Hourly aggregates have no record id: a deletion of an aggregated type re-reads the last 30 days of hours.
- **Docs to update with each step:** ARCHITECTURE.md (Room versions, second database), fitness.md, ADR-0015 (scope; a
  new ADR for the sensitive database), EXPORT_FORMAT.md, PLAY_DECLARATIONS.md, site/privacy.html, the rationale screen.
