# Taskmonium export format, version 1

> **Status 2026-12-07:** version 1 is final (DATA-04). Settings › Data & backup › **Export backup** writes it (DATA-01);
> `core:portability` holds the writer and the checking reader (DATA-05); **Import backup** reads it back (DATA-08, §6.2)
> and the weekly automatic backup writes one next to its database copy (DATA-15). The mirror folder (DATA-07) and
> encryption (DATA-12) come later. The database backup (D-2, `VACUUM INTO`) stays alongside it.
>
> This document is a **public contract**: the Android importer, the mirror folder and the planned web platform (WEB
> epic) depend on it. Change it only following [§7 Versioning](#7-versioning). JSON schemas and a golden sample are
> in [schemas/v1/](schemas/v1/); `ArchiveTest` checks that the writer still produces the sample byte for byte and that
> the reader still reads it.
>
> **What version 1 holds:** screen time sessions, apps, categories, goals and limits, the custom-goal log, and (since
> FIT-16) fitness hours and activity sessions, and (since HCD-16) health records and sleep. Exercise routes, laps and
> segments are not part of it yet. Cycle tracking and sexual activity are never exported (HCD-09, H4).

## 1. Goals
- **Open and boring:** JSON for metadata, CSV for the large table, ZIP for single-file transport. Readable by
  spreadsheets, Python/pandas, DuckDB, browsers (JavaScript), without Taskmonium.
- **Delta-friendly:** sessions are partitioned **per month**, so a continuously updated copy (the mirror folder)
  rewrites one small file per run, not the whole history.
- **Multi-device:** every session row carries the device it was recorded on, so exports from several phones can be
  merged without collisions.
- **Safe to read while being written:** the manifest is written last and lists a SHA-256 per file.

## 2. Two containers, one layout

| Container | When | Shape |
|-----------|------|-------|
| **Archive** | One-shot export / scheduled backup (DATA-01, DATA-15) | `taskmonium-<deviceLabel>-<yyyyMMdd-HHmmss>.zip`, uncompressed layout below at the zip root |
| **Mirror folder** | Continuously updated copy (DATA-07) | `<chosen folder>/Taskmonium/<device_id>/` with the same layout, not zipped |

Several devices can mirror into the **same** chosen folder (e.g. one synced cloud folder): each writes only its own
`<device_id>/` subfolder, so they never overwrite each other. A reader merges all subfolders.

```
manifest.json          # written LAST; describes everything else
apps.json              # app metadata (labels, categories, hidden flags)
categories.json        # user categories
rules.json             # goals & limits
goal_entries.csv       # what was logged by hand for custom goals
rule_results.csv       # how each finished goal window ended (GOAL-10), since 2026-12
achievements.json      # achievements earned (ACH-06), since 2026-12
goal_groups.json       # goal groups and their goals (ACH-07), since 2026-12
fitness_hourly.csv     # Health Connect hourly totals (FIT-16), only when there are any
activity_sessions.csv  # Health Connect activity sessions (FIT-16), only when there are any
activity_session_values.csv # per-session values such as steps (FIT-16)
health_records.csv     # other Health Connect records (HCD-16), only when there are any
health_record_values.csv # their fields (HCD-16)
sleep_sessions.csv     # sleep (HCD-16), only when there is any
sleep_stages.csv       # its stages (HCD-16)
sessions/
  2026-11.csv          # all sessions whose local day is in Nov 2026
  2026-12.csv
  ...
```

## 3. `manifest.json`

```json
{
  "format": "taskmonium-export",
  "formatVersion": 1,
  "exportedAt": "2026-11-30T21:15:03Z",
  "kind": "archive",
  "app": { "applicationId": "com.vkoukoutsas.taskmonium", "versionName": "1.0.0", "dbSchemaVersion": 8 },
  "sourceDevice": {
    "id": "6f1c2a8e-4b1d-4c5e-9a57-3f0e2b9d1c44",
    "label": "Pixel 9",
    "model": "Pixel 9",
    "sdkInt": 37,
    "timeZone": "Europe/Berlin"
  },
  "devices": [
    { "id": "6f1c2a8e-4b1d-4c5e-9a57-3f0e2b9d1c44", "label": "Pixel 9", "aliasOf": null },
    { "id": "0b7d9e12-5a3c-4f80-8d61-2c9e7a4b5f10", "label": "Old phone", "aliasOf": "6f1c2a8e-4b1d-4c5e-9a57-3f0e2b9d1c44" }
  ],
  "range": { "firstDay": "2025-03-02", "lastDay": "2026-11-30" },
  "coverage": [
    { "deviceId": "6f1c2a8e-4b1d-4c5e-9a57-3f0e2b9d1c44", "from": "2025-03-02T07:12:40Z", "to": "2026-11-30T21:10:00Z" }
  ],
  "files": {
    "apps.json":           { "sha256": "…", "bytes": 48211, "rows": null },
    "categories.json":     { "sha256": "…", "bytes": 912, "rows": null },
    "rules.json":          { "sha256": "…", "bytes": 640, "rows": null },
    "sessions/2026-11.csv": { "sha256": "…", "bytes": 551204, "rows": 7840 },
    "goal_entries.csv":    { "sha256": "…", "bytes": 2210, "rows": 41 }
  },
  "encryption": null
}
```

| Field | Meaning |
|-------|---------|
| `formatVersion` | Integer; readers must refuse **higher** versions they don't know and accept all lower ones |
| `kind` | `archive` or `mirror` |
| `sourceDevice` | The device that wrote this export |
| `devices` | Every device whose sessions are included (an archive also contains imported history). `aliasOf` = DATA-09 alias |
| `range` | Local days with sessions (inclusive); `null` when there are none |
| `coverage` | Windows in which the export holds **every** session a device recorded, see §3.1. May be empty |
| `files` | Every data file with SHA-256 (hex) and size in bytes; `rows` (data rows, header excluded) for CSVs, `null` for JSON. Files are listed in the order they were written. A file not listed must be ignored |
| `encryption` | `null` in version 1. Later the DATA-12 block (algorithm, KDF, salt, nonce); encrypted files keep their names with suffix `.enc`. A reader that doesn't know the block refuses the archive |

Instants are ISO-8601 in UTC (`2026-11-30T21:15:03Z`), local days `YYYY-MM-DD`. Recorded days and UTC instants are
never mixed: a session's `day` is the local day it was recorded in, `start_ms`/`end_ms` are instants.

### 3.1 Coverage

`coverage` says where the export is **authoritative**: from `from` (inclusive) to `to` (exclusive), the export holds
every session device `deviceId` recorded, so a session of that device missing in that window did not happen (or was
removed). Outside the windows the export says nothing: an importer may only replace or remove existing sessions of
that device within a window, and only adds sessions outside one (DATA-08).

Taskmonium writes one window per export, for the phone that wrote it: from the first session that phone stored to
the end of the last completed ingestion, read before any data, so the window never claims more than the export holds.
An export with no sessions, or before the first ingestion, has no window. Imported phones get no window: their
sessions are included, but this phone can't vouch that it holds all of them.

## 4. `sessions/YYYY-MM.csv`

RFC 4180 CSV, UTF-8 (no BOM), `\n` line endings, header row, comma separator.

```csv
device_id,package_name,start_ms,end_ms,day
6f1c2a8e-4b1d-4c5e-9a57-3f0e2b9d1c44,com.android.chrome,1764500400000,1764501120000,2026-11-30
6f1c2a8e-4b1d-4c5e-9a57-3f0e2b9d1c44,com.whatsapp,1764501125000,1764501300000,2026-11-30
```

| Column | Type | Meaning |
|--------|------|---------|
| `device_id` | UUID | Device that recorded the session |
| `package_name` | string | Android package |
| `start_ms`, `end_ms` | integer | Unix epoch milliseconds (UTC). `end_ms > start_ms` |
| `day` | `YYYY-MM-DD` | **Local** day the session belongs to (sessions never cross local midnight, see USAGE_TRACKING.md §4). Defines the month file |

- **Identity key:** (`device_id`, `package_name`, `start_ms`). Unique within an export, and used for idempotent import.
- Rows sorted by `start_ms` (then `device_id`, `package_name`). Derived values (duration = `end_ms - start_ms`,
  totals, opens) are not stored. Only months with sessions have a file.
- A session split at local midnight is two rows; the second starts where the first ends. Readers that count "opens"
  treat a row that starts exactly where a row of the same device and app ends as a continuation.
- Hidden apps **are** included (with their hidden flag in `apps.json`); readers decide whether to filter.

### 4.1 Free text and the formula guard (REV-14, SEC-05)

Spreadsheets run a cell as a formula when it starts with `=`, `+`, `-` or `@`, and some also after a leading tab or
carriage return (CSV injection). So that opening an export can't run anything, **free-text columns** carry a guard:

| File | Free-text columns |
|------|-------------------|
| `goal_entries.csv` | `note` |
| `rule_results.csv` | `definition` |
| `activity_sessions.csv` | `title`, `notes` |
| `health_records.csv` | `title`, `notes`, `payload` |
| `health_record_values.csv` | `text_value` |
| `sleep_sessions.csv` | `title`, `notes` |

- **Writing:** a value whose first character, after any leading `'`s, is one of `=` `+` `-` `@` TAB (U+0009) or CR
  (U+000D) is written with one more `'` in front (`=SUM(A1)` → `'=SUM(A1)`, `'=x` → `''=x`). Every other value is
  written unchanged (`plain`, `'quoted'`, `a=b`, `{"kg":72.5}`). Then the usual RFC 4180 quoting applies.
- **Reading:** a value that starts with `'` and whose first character after its leading `'`s is one of those six loses
  its first `'`; every other value is read unchanged. Reading undoes writing exactly, so a value round-trips byte for
  byte. Empty still means none.
- Only the columns above are guarded. Ids, keys, package names, days and numbers (`-3600` in a zone offset) are never
  changed. Other tools reading these columns should apply the reading rule to get the original text.
- Files written before REV-14 have no guard; a free-text value there that starts with `'` followed by one of the six
  characters loses its first `'` when read by a newer reader.

## 5. `apps.json`, `categories.json`, `rules.json`

```json
// apps.json
[ { "packageName": "com.whatsapp", "label": "WhatsApp", "categoryUid": "c3a1…", "hidden": false,
    "hiddenByUser": null, "systemCategory": "SOCIAL", "installed": true, "firstSeen": "2025-03-02T08:11:00Z" } ]

// categories.json
[ { "uid": "c3a1…", "name": "Social", "colorArgb": "#FF00696B", "iconKey": "forum", "sortOrder": 0 } ]

// rules.json
[ { "uid": "r9f0…",
    "target": { "type": "APP", "packageName": "com.instagram.android", "categoryUid": null, "label": "Instagram",
                "activity": null },
    "type": "LIMIT", "metric": "SCREEN_TIME", "amount": 30,
    "period": { "type": "DAY", "startDay": null, "endDay": null },
    "activeDays": ["MON","TUE","WED","THU","FRI"], "enabled": true,
    "custom": null, "icon": null, "reminderMinute": null, "archivedAt": null } ]
```

- `target.type`: `APP` (`packageName`), `CATEGORY` (`categoryUid`; `null` for a disabled draft whose category was
  deleted), `TOTAL`, `FITNESS` (`activity`: `WALKING_HIKING`, `CYCLING` or `null` = any), `CUSTOM` (name in `label`).
  `label` is the target's name when the rule was last saved.
- `type`: `LIMIT` | `MAX_GOAL` | `MIN_GOAL` (see features/goals.md).
- `metric`: `SCREEN_TIME` (minutes) | `STEPS` | `ACTIVITY_MINUTES` | `ACTIVITY_SESSIONS` | `CUSTOM` (the custom goal's
  unit). `amount` is for the whole period, in that unit.
- `period.type`: `DAY` | `WEEK` | `MONTH` | `YEAR` (calendar year, CMB-07, additive) | `CUSTOM`
  (`startDay`..`endDay`, inclusive) | `ONCE` (`startDay`, optional due day `endDay`).
- **Repeat counts (CMB-07, additive):** `repeatUnit` `DAY` | `WEEK` with `repeatCount` N: the goal is met on N days
  (of its `activeDays`) or N weeks of its `WEEK`, `MONTH` or `YEAR` period, and `amount` is for each day or week. A
  week counts in the month or year it ends in. Absent or `null` = no repeat count. A reader that doesn't know a
  `repeatUnit` value ignores the repeat count.
- `custom`: for `CUSTOM` targets, `{ "kind": "CHECK" | "AMOUNT", "unit": …, "step": … }`; `icon` is an emoji.
- `reminderMinute`: minute of the day (0–1439), `null` = a random time in the shared window. `archivedAt`: instant,
  `null` = active.
- **Combined goals (CMB-06, additive):** `target.type` `COMBINED`, `type` `MIN_GOAL`, `metric` `COMBINED` with
  `amount` 100 (percent of the closest part). `parts` lists the uids of its two goals, "either" first; it is empty
  (or absent, in older files) for other goals. A goal with `partOnly: true` exists only as a part of a combined goal
  and is not shown on its own; absent = `false`. A dated combined goal is `ONCE` with `startDay` = `endDay`.
- Categories and rules are referenced by stable `uid` (UUID), never by database row id (DATA-06; categories have a
  uid since database version 8).
- `hidden` = effective value; `hiddenByUser` = explicit user choice (`null` = default).
- Unknown values of an enum-like string (a future `metric`, say) are kept as text by readers that don't use them.

### `goal_entries.csv`

Same CSV rules as §4. One row per thing logged by hand for a custom goal.

```csv
uid,rule_uid,day,logged_at_ms,amount,note
e0000000-0000-4000-8000-000000000001,a1f0c9e2-0000-4000-8000-000000000002,2026-11-30,1764500000000,2,
```

| Column | Meaning |
|--------|---------|
| `uid` | Stable id of the entry (identity key) |
| `rule_uid` | The goal in `rules.json` |
| `day` | Local day the entry counts for (may be backdated) |
| `logged_at_ms` | When it was recorded (epoch ms) |
| `amount` | Integer in the goal's unit (1 for a check) |
| `note` | Optional text; empty = none. Free text with the formula guard (§4.1) |

### `rule_results.csv` (additive, 2026-12)

How each finished window of a goal ended (GOAL-10). Results are kept when a goal is deleted, so `rule_uid` may name a
goal that is not in `rules.json`. Identity key (`rule_uid`, `unit`, `first_day`).

```csv
rule_uid,unit,first_day,last_day,status,amount,target,met_by_part_uid,source,computed_at_ms,definition
a1f0c9e2-0000-4000-8000-000000000002,PERIOD,2026-11-30,2026-11-30,MET,2,2,,BACKFILL,1764580000000,"{""type"":""MIN_GOAL""}"
```

| Column | Meaning |
|--------|---------|
| `unit` | `PERIOD` (the goal's own window), `DAY` or `WEEK` |
| `first_day`, `last_day` | The window, local days, inclusive |
| `status` | `MET`, `NOT_MET`, `RESPECTED`, `OVER`, `NO_DATA`, `PAUSED` or `INACTIVE` |
| `amount`, `target` | In the metric's base unit (ms, steps, sessions, the custom unit); empty when unknown |
| `met_by_part_uid` | For a combined "any" goal, the part that reached it; empty otherwise |
| `source` | `FINAL`, `BACKFILL` (worked out from history) or `RECALC` (recalculated on request) |
| `computed_at_ms` | When it was worked out (epoch ms) |
| `definition` | The goal's definition when it was worked out, as JSON. Formula guard as free text (§4.1) |

### `achievements.json` and `goal_groups.json` (additive, 2026-12)

```json
[{ "uid": "…", "kind": "STREAK", "scope": "RULE", "threshold": 7, "earnedDay": "2026-12-05",
   "earnedAt": "2026-12-06T03:00:00Z", "source": "FINAL", "ruleUid": "…", "ruleName": "Walk",
   "scopeRef": null, "scopeName": null }]
```

- `kind`: `COMPLETIONS`, `PERFECT_DAYS`, `PERFECT_WEEKS`, `PERFECT_MONTHS`, `PERFECT_RUN` or `STREAK`. `scope`: `RULE`,
  `SCREEN_TIME`, `FITNESS`, `PERSONAL`, `COMBINED`, `CATEGORY`, `GROUP` or `TOTAL`.
- `ruleUid` (for `COMPLETIONS` and `STREAK`) may name a deleted goal; `ruleName` and `scopeName` are the names when it
  was earned. `scopeRef` is a category `uid` (`CATEGORY`) or group `uid` (`GROUP`); `null` when that category was
  deleted. `uid`s are unique.
- `goal_groups.json`: `[{ "uid", "name", "icon", "createdAt", "ruleUids": [...] }]`; every `ruleUids` entry is a goal
  in `rules.json`.
## 6. Writing rules (Android side)

1. **Atomic files:** write `name.tmp`, then rename it to the final name, replacing the old file.
2. **Manifest last:** the manifest is only written after all files it lists are complete. Readers verify the hashes,
   and on a mismatch (a sync still in progress) they retry later or use the previous state.
3. **Mirror deltas:** after each ingestion, rewrite only months whose sessions changed (usually the current month,
   two around month boundaries) plus changed metadata files, then the manifest.
4. **Archive:** same files, zipped (DEFLATE). About 25 MB of CSV for 5 years of typical use compresses to roughly 4–6 MB.
   The archive is written as a stream, one month of sessions at a time; entries carry a fixed timestamp, so the same
   data always gives the same bytes. If writing fails, the partial file is deleted where the storage provider allows.

### 6.1 Reading and validation

A reader checks the whole archive before using any of it (`ArchiveReader`), and refuses it on the first problem:

- **Bounds:** at most 2,000 entries and 256 MB unpacked (defaults); folder entries count toward the 2,000 too. Entry
  names must be relative, without `..`, `.`, `\` or `:`, and unique.
- **Memory:** the zip is read once, as a stream. Each entry is hashed, counted and parsed while it is unpacked, and
  only its parsed rows are kept, never its bytes or decoded text. As the manifest comes last, the hashes, sizes, row
  counts and any error in a file are checked once it has been read, and nothing is returned before that.
- **Manifest:** present, `format` = `taskmonium-export`, `formatVersion` between 1 and the reader's version,
  `encryption` `null`, `exportedAt` an instant, device ids unique, `sourceDevice` listed in `devices`, every coverage
  window for a listed device and not empty.
- **Files:** every listed file present with its size and SHA-256; every CSV it reads (`goal_entries.csv` included)
  with the manifest's `rows`. Unlisted files are ignored, even if they don't parse.
- **CSV syntax:** RFC 4180 as in §4; a quoted field must be followed by a comma, a line end or the end of the file
  (`"a"b` is refused), and a quote may not appear inside an unquoted field.
- **Rows:** required CSV columns present (extra columns ignored, by name); sessions have a package, `end_ms > start_ms`,
  a `day` in their month file and a listed device; identity keys unique; numbers, days and instants parse. Integer
  columns (`amount`, zone offsets, `hc_type`, `recording_method`, `device_type`, `stage`) must fit a 32-bit signed
  integer and are refused, never truncated, when they don't. Activity sessions, health records, sleep sessions and
  sleep stages have `end_ms >= start_ms`; a goal window or a rule's `period` has its start day on or before its end
  day.
- **References:** an app's category, a rule's category, a combined goal's `parts` and an entry's goal exist in the
  archive; colors are `#AARRGGBB`.

### 6.2 Importing (Android, DATA-08)

Settings › Data & backup › **Import backup** reads and checks the whole file (§6.1), shows what it would add and keep,
and writes nothing until the user confirms. The import then runs in one database transaction, never at the same time
as an ingestion. Importing the same file again adds nothing.

- **Whose sessions.** A device id is resolved through `aliasOf`. Ids this phone knows are used as they are; for an
  unknown source the user says whether the file was made on **this phone** (before a reinstall or reset, when the
  export id changed: DATA-09a) or on **another phone**. The same model name suggests this phone.
- **This phone:** only sessions starting before the first session stored here are added, the last one clipped to end
  there, as this phone's own history. Android's log and ingestion own everything after it. The old id is remembered
  as an alias of this phone, and later exports list it with `aliasOf`.
- **Another phone:** its sessions keep their device id and are never merged with this phone's (a piece continues only
  a piece of the same device). Inside that device's coverage windows, stored sessions are replaced, but only by an
  export newer (`exportedAt`) than the last one imported for it; elsewhere rows are only added, by identity key. They
  are stored and exported; the app's screens show this phone only until per-device views (DATA-10).
- **Categories** match by `uid`, then by name (case and surrounding spaces ignored); unmatched ones are added after
  this phone's. **Apps** missing here are added; for apps this phone has, an imported category or hidden choice is
  applied only where this phone has none. **Goals** and **log entries** are added by `uid`; a category goal whose
  category could not be matched is added as a disabled draft. A **combined goal** new to this phone brings its links
  to its parts; a link is written only when both goals exist after the import, and a combined goal left with fewer
  than two parts is read as a paused draft. A combined goal this phone already has keeps the parts it has here.
- **Results, achievements and groups** (ACH-06) are added; this phone's own win: a result for the same window, an
  achievement already earned here (same kind, goal, scope and threshold) and a group with the same `uid` stay as they
  are. Imported achievements are not celebrated again. A category achievement whose category was deleted before the
  export is skipped. A group's goal is linked only when that goal exists after the import.
## 7. Versioning
- **Additive changes** (new optional JSON fields, new CSV columns **appended at the end**, new files): same
  `formatVersion`. Readers **must ignore** unknown fields, columns and files.
- **Breaking changes** (renamed or removed fields, changed meanings): `formatVersion + 1`. The app keeps
  reading every older version (golden files per version in `docs/schemas/v<N>/`, tested in DATA-05).
- The export format is independent of the Room schema (`app.dbSchemaVersion` is informational only).

## 8. Privacy
An export contains your complete usage history: which apps, when, and for how long. It's sensitive.
Taskmonium never uploads it (no INTERNET permission); where it goes is decided by the location you pick. Use DATA-12
encryption for cloud locations you don't fully trust.

## 9. Reading it elsewhere (examples for the WEB epic)

```sql
-- DuckDB (desktop or DuckDB-WASM in a browser): minutes per app per day, all devices
SELECT day, package_name, SUM(end_ms - start_ms) / 60000 AS minutes, COUNT(*) AS opens
FROM read_csv('Taskmonium/*/sessions/*.csv', header = true)
GROUP BY ALL ORDER BY day, minutes DESC;
```

```python
# pandas
import pandas as pd, glob
s = pd.concat(pd.read_csv(f) for f in glob.glob("Taskmonium/*/sessions/*.csv"))
s["minutes"] = (s.end_ms - s.start_ms) / 60000
s.groupby(["day", "package_name"]).minutes.sum()
```

## Not-tracked apps (DNT-09, additive in version 1)
Written only when the user stopped tracking at least one app; readers that don't know them ignore them (Â§7).
- `untracked.json`: `[{"packageName", "mode", "effectiveAt"}]`, sorted by package. `mode` is `DAILY_TOTALS`
  (only time per day kept), `EXCLUDE` (nothing kept) or `TRACKED` (tracked again; no detail before `effectiveAt`,
  an ISO-8601 UTC instant).
- `untracked_daily.csv`: `device_id,package_name,day,foreground_ms`, one row per kept app per recorded day, sorted by
  day, device and package. Identity key (`device_id`, `package_name`, `day`); `foreground_ms` is 0..25 h. Readers
  show these as an "Other" group. Kept totals of `EXCLUDE` apps are never written.

Export never writes a session that a local policy protects (any session of a `DAILY_TOTALS`/`EXCLUDE` app, or one
of a `TRACKED` app starting before its cutoff), whatever is stored.

Import applies **this phone's** policies first, to the preview too: such sessions, the app rows and app goals of
not-tracked apps (with their results, entries, group memberships and combined-goal links) are dropped, and kept
totals of excluded apps are dropped. Kept totals are added per app and day (several phones' totals of a day add up);
a day this phone already has for the app stays. The file's own `untracked.json` is not applied: a policy changes
only through the app's own confirmation (A-DNT-10).
## Fitness (FIT-16, additive in version 1)

Written only when the phone has fitness data; readers that don't know them ignore them (§7). They are this phone's copy
of Health Connect, which stays the source: after a reinstall, re-importing from Health Connect brings the same data.

- `fitness_hourly.csv`: `metric,start_ms,value`, one row per metric per UTC hour (`start_ms` is the hour's start),
  sorted by hour and metric. Identity key (`metric`, `start_ms`). `metric` is `steps` today.
- `activity_sessions.csv`: `hc_id,start_ms,end_ms,zone_offset_s,end_zone_offset_s,hc_type,activity,title,
  source_package,recording_method,active_ms,last_modified_ms,notes,device_type,has_route,planned_session_id,
  deleted_in_hc_ms,hidden_at_ms`, sorted by start. `hc_id` is the Health Connect record id (unique); `hc_type` the raw
  Health Connect exercise type and `activity` Taskmonium's key (`walking`, `hiking`, `biking`, `biking_stationary`);
  `has_route` is `1` or `0`; `deleted_in_hc_ms` was set in older exports when a record had been deleted in Health
  Connect (since REV-15, soft-deleted Health Connect rows `deleted_in_hc_ms != null` are excluded from exports);
  `hidden_at_ms` when the user hid it from totals and goals (FIT-19). Empty means null.
- `activity_session_values.csv`: `hc_id,metric,value`; every `hc_id` is in `activity_sessions.csv`.

Import adds them only when the file was made on **this phone** (the tables have no device, so another phone's steps
would add up with this phone's). What this phone already has wins: an hour, session or value already stored stays as
synced; a hidden mark is added.

## Health records and sleep (HCD-16, additive in version 1)

Written only when the phone has such data, like the fitness files; empty means null. Rows soft-deleted in Health Connect
(`deleted_in_hc_ms != null`) and their child values/stages are excluded from exports (since REV-15; the
`deleted_in_hc_ms` column remains for older exports).

- `health_records.csv`: `hc_id,record_type,start_ms,end_ms,start_zone_offset_s,end_zone_offset_s,source_package,
  recording_method,device_type,title,notes,payload,last_modified_ms,deleted_in_hc_ms`, sorted by start. `hc_id` is
  unique; `record_type` is Taskmonium's key (`weight`, `heart_rate`, ...); `payload` is the record's JSON detail.
- `health_record_values.csv`: `hc_id,field,num_value,text_value`; every `hc_id` is in `health_records.csv`.
- `sleep_sessions.csv`: `hc_id,start_ms,end_ms,start_zone_offset_s,end_zone_offset_s,title,notes,source_package,
  recording_method,device_type,last_modified_ms,deleted_in_hc_ms`.
- `sleep_stages.csv`: `hc_id,start_ms,end_ms,stage` (Health Connect's stage number); every `hc_id` is in
  `sleep_sessions.csv`.

The sensitive database (cycle tracking, sexual activity: HCD-09) is never written, with no option to include it.
Import treats these files like the fitness files: from this phone's archive only, and what is stored here wins.

## Open questions
- Store the UTC offset per session (exact local time-of-day across time-zone travel)? It would be an appended CSV
  column, so additive.
- A Parquet variant for very large histories? CSV is fine at the expected sizes (§6.4); revisit for the WEB epic.

## Decisions made when freezing version 1 (DATA-04, 2026-12-07)

- Covered windows: `coverage` in the manifest (§3.1); ordering: sessions by `start_ms`, files listed in write order.
- Import replaces records only within a window of verified coverage; elsewhere it only adds.
- Recorded days (`day`, local) and instants (`*_ms`, `*At`, UTC) are separate fields with separate types.
- Validation and bounds: §6.1. Changing the meaning of an existing field needs a new `formatVersion` (§7).
- Import (DATA-08, 2026-12-07): §6.2. Covered by `ImportPlannerTest` (this phone, aliases, another phone's newer and
  older exports, categories, apps, goals) and `ImportDaoJvmTest` (idempotent writes, windows, per-device starts).
  Local privacy cutoffs: `ArchiveExporterTest` (DNT-09). Still to add: golden multi-device fixtures.
