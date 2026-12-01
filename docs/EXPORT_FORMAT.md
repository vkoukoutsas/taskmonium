# Taskmonium export format, version 1 (DRAFT)

> **Status 2026-12-01 (D-2):** not implemented yet. Until it is, Settings › Data & backup offers an exact copy of the
> database (`VACUUM INTO`) with a restore into the same app; that copy is not this open format.

> **Status:** draft for review (DATA-04). Nothing writes or reads this format yet. Once DATA-05 ships, this document
> is a **public contract**: the Android importer, the mirror folder, and the planned web platform (WEB epic) all
> depend on it. Change it only following [§7 Versioning](#7-versioning).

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
  "app": { "applicationId": "com.vkoukoutsas.taskmonium", "versionName": "1.0.0", "dbSchemaVersion": 2 },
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
  "files": {
    "apps.json":           { "sha256": "…", "bytes": 48211 },
    "categories.json":     { "sha256": "…", "bytes": 912 },
    "rules.json":          { "sha256": "…", "bytes": 640 },
    "sessions/2026-11.csv": { "sha256": "…", "bytes": 551204, "rows": 7840 }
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
| `range` | Local days covered (inclusive) |
| `files` | Every data file with SHA-256 (hex) and size; `rows` for CSVs. A file not listed must be ignored |
| `encryption` | `null`, or the DATA-12 block (algorithm, KDF, salt, nonce). Encrypted files keep their names with suffix `.enc` |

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
- Rows sorted by `start_ms`. Derived values (duration = `end_ms - start_ms`, totals, opens) are not stored.
- Hidden apps **are** included (with their hidden flag in `apps.json`); readers decide whether to filter.

## 5. `apps.json`, `categories.json`, `rules.json`

```json
// apps.json
[ { "packageName": "com.whatsapp", "label": "WhatsApp", "categoryUid": "c3a1…", "hidden": false,
    "hiddenByUser": null, "systemCategory": "SOCIAL", "installed": true, "firstSeen": "2025-03-02T08:11:00Z" } ]

// categories.json
[ { "uid": "c3a1…", "name": "Social", "colorArgb": "#FF00696B", "iconKey": "forum", "sortOrder": 0 } ]

// rules.json
[ { "uid": "r9f0…", "target": { "type": "APP", "packageName": "com.instagram.android" },
    "type": "LIMIT", "minutesPerDay": 30, "activeDays": ["MON","TUE","WED","THU","FRI"], "enabled": true } ]
```

- `target.type`: `APP` (`packageName`), `CATEGORY` (`categoryUid`), `TOTAL`.
- `type`: `LIMIT` | `MAX_GOAL` | `MIN_GOAL` (see features/goals.md).
- Categories and rules are referenced by stable `uid` (UUID), never by database row id (DATA-06).
- `hidden` = effective value; `hiddenByUser` = explicit user choice (`null` = default).

## 6. Writing rules (Android side)

1. **Atomic files:** write `name.tmp`, then rename it to the final name, replacing the old file.
2. **Manifest last:** the manifest is only written after all files it lists are complete. Readers verify the hashes,
   and on a mismatch (a sync still in progress) they retry later or use the previous state.
3. **Mirror deltas:** after each ingestion, rewrite only months whose sessions changed (usually the current month,
   two around month boundaries) plus changed metadata files, then the manifest.
4. **Archive:** same files, zipped (DEFLATE). About 25 MB of CSV for 5 years of typical use compresses to roughly 4–6 MB.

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

## Not-tracked apps
- Filter detail and metadata for every protected history interval before exporting. Retained daily totals can be
  omitted at the user's choice. Exclude-all periods contribute no usage data. After Track again, only detail from
  the confirmed cutoff onward can be exported. See [Do-not-track](features/do-not-track.md).
- `untracked.json` (optional): DATA-04 must define mode and effective cutoff alongside package identity. Preview
  imported policy changes and preserve local protection. Reduce matching incoming sessions only where the
  applicable policy permits daily totals.
- `untracked_daily.csv` (optional): `device_id,package_name,day,foreground_ms`, one row per not-tracked app per day.
  Identity key (`device_id`, `package_name`, `day`). Readers show these as an "Other" group.

## Planned additive files
- `rule_results.csv` (with GOAL-10, ADR-0013): `rule_uid,day,used_ms,limit_minutes,type,status`. These are daily
  snapshots, so history imported on another device shows the same streaks.

## Open questions
- Store the UTC offset per session (exact local time-of-day across time-zone travel)? It would be an appended CSV
  column, so additive.
- A Parquet variant for very large histories? CSV is fine at the expected sizes (§6.4); revisit for the WEB epic.

## Before freezing version 1 (DATA-04)

Specify how a manifest declares source-specific covered windows and ordering. Import may replace an older record only within verified authoritative coverage. Add fixtures for mixed devices, unknown/partial coverage, duplicate and older archives, local privacy cutoffs and metadata conflicts. Keep recorded day and UTC instants distinguishable. Define validation and bounded staging for corrupt/oversized archives, and version any change to the meaning of an existing field.
