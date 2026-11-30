# Feature: Data portability (export, mirror folder, import)

- **Module:** `feature:portability` (UI), `core:portability` (format), `core:work` (mirror and backup scheduling)
- **Backlog epic:** DATA (DATA-01, 04–16)
- **Status:** planned (M4). Nothing implemented yet. Decision: [ADR-0012](../adr/0012-data-portability.md).
  Format: [EXPORT_FORMAT.md](../EXPORT_FORMAT.md).

## Goal
Your usage history shouldn't be locked inside the app's private storage. Make it:
1. **Backed up** where you choose (local folder, SD card, Google Drive, any cloud app with a document provider),
2. **Reusable** by other tools: a future web platform, spreadsheets, scripts, in an open documented format,
3. **Movable** to another phone or build (old phone → new phone, debug → release) without losing history,

while the app itself stays **offline** (no INTERNET permission, ADR-0004). The user's chosen storage provider or sync
app does any cloud transfer. **Room stays the live database**; exported files are copies.

## Delivery order
1. **Phase A, manual:** Export backup + Import backup in Settings (DATA-01, DATA-08, DATA-14) on top of the format
   and device identity (DATA-04/05/06), verified by the restore runbook (DATA-18). Test Android Auto Backup and device
   transfer alongside (DATA-03), and decide on the OS cloud copy (DATA-17).
2. **Phase B, automatic:** mirror folder (DATA-07), weekly archives (DATA-15), aliases and device filter
   (DATA-09/10), categories/rules import (DATA-16), cloud guide (DATA-13).

## User stories
| ID | Story |
|----|-------|
| DATA-01 | As a user I can save my whole history as one file wherever I want, as a backup or to open on a computer |
| DATA-07 | As a user I pick a folder once, and the app keeps an up-to-date copy of my data there automatically |
| DATA-15 | As a user I get a weekly backup file in that folder, and old ones are cleaned up |
| DATA-08 | As a user I can import a file or folder from another phone (or an older build), without duplicates |
| DATA-09 | As a user I can say "this old phone was me", so its history continues my current timeline |
| DATA-10 | As a user I can view this phone only, all devices, or one device |
| DATA-16 | As a user my categories and goals come along when I import |
| DATA-13 | As a user I know which cloud options work and how to set them up |
| DATA-12 | As a user I can password-protect exports I put in the cloud |

## Screens & states
Entry: Settings → **Data & backup** (DATA-14). It replaces the "Export comes later" row.

| Screen / sheet | Content | States |
|----------------|---------|--------|
| Data & backup | **This device:** label (editable), device id (short). **Backup folder:** chosen folder, last written, "Change", "Stop". **Export now** button. **Weekly backups:** toggle + keep N. **Import** button. **Devices:** list with row counts, alias toggle | No folder yet / OK / Error (permission lost, folder missing, disk full) with "Choose folder again" |
| Export progress | Determinate progress (months written), then "Saved to …" with Share/Open | Running / Done / Failed |
| Import preview | Source device(s), date range, sessions, apps, categories, rules; "Merge as separate device" (default) or "This was me" (alias); Import | Validating / Invalid (version too new, hash mismatch) / Ready / Importing / Done with a report |

## Data
- **Schema v2 (DATA-06):** `usage_sessions.device_id` (existing rows = this device's id), unique
  (device_id, package_name, start_ms); `devices` table (id, label, alias_of, last_imported_export_at);
  `categories.uid`, `usage_rules.uid`. AutoMigration + `MigrationTest`.
- **Ingestion change (protects restored history):** today the ingester deletes and replaces all sessions from the
  last run's day onward. After a restore, the next refresh would wipe imported sessions for overlapping days.
  `replaceFromDay` must delete only rows with `device_id = this device`; imported rows (carrying their source device
  id from the archive) are never touched by ingestion.
- **Reinstall on the same phone:** DataStore is wiped, so the reinstalled app gets a **new** device id and
  re-ingests the ~week the OS still has, while the restored archive covers the same days under the old id. A
  **same-phone alias** (DATA-09) resolves this: per day, this device's own rows win and the alias's rows for that day
  are hidden, so nothing is counted twice. A **previous-phone** alias sums instead (both phones may have been used that day).
- **Import transaction:** the archive is fully validated and parsed into memory or a temporary table before anything
  is written; then sessions, apps, categories, rules and devices are applied in **one** Room transaction.
- **DataStore:** this device's id and label; mirror tree URI; per-file hashes of the last mirror write (to skip
  unchanged files); weekly backup settings.
- **Repository:** `PortabilityRepository` in `core:data` (export, mirror, import orchestration) using
  `core:portability` (format, pure Kotlin) and a `DocumentStorageDataSource` (SAF via ContentResolver and DocumentFile).
- **Queries:** device filter parameter added to the aggregate queries (DATA-10); "This phone" = this device + its aliases.

## Not-tracked apps (DNT-09)
- Exports never contain sessions or metadata of not-tracked apps (there are none in the DB, by DNT-02/04), only
  their **daily totals** (`untracked_daily.csv`) and the list (`untracked.json`); both opt-out in the export dialog.
- Import converts incoming sessions of packages on this phone's not-tracked list into daily totals (never stores the
  sessions) and merges incoming `untracked_daily.csv` rows idempotently.
- After a conversion, the mirror rewrites **every** month file that contained the package (not just the current
  month), so the detail in your backup folder is erased too. Archives saved earlier can't be changed; the dialog says so.

## Background work
- After each successful ingestion, `MirrorWorker` (chained in `core:work`) writes changed months + metadata +
  manifest (DATA-07). Writes are tiny: one month file is about 0.5 MB.
- Weekly `ArchiveBackupWorker` (DATA-15).
- Both use the persisted SAF permission. If the URI is no longer accessible, record the error for the Data screen;
  don't retry endlessly.

## Navigation
Settings → Data & backup (`feature:portability`, route `PortabilityRoute`). The SAF pickers are system UI
(`ActivityResultContracts.CreateDocument("application/zip")`, `OpenDocumentTree`, `OpenDocument`).

## Permissions / platform APIs
- **Storage Access Framework** only: `ACTION_CREATE_DOCUMENT`, `ACTION_OPEN_DOCUMENT_TREE` with
  `takePersistableUriPermission`, `ACTION_OPEN_DOCUMENT`. **No storage permission** is needed.
- Not used: `MANAGE_EXTERNAL_STORAGE` (Play-restricted), MediaStore Downloads (the app loses access to its own
  files after a reinstall), INTERNET / Drive REST API (ADR-0004).
- Provider support varies: Google Drive supports saving a single file (DATA-01) but may not offer folder-tree access
  for the mirror. To be verified in DATA-13; the fallback is a local folder synced by a sync app.

## Edge cases & errors
- **Same file imported twice:** no changes (identity key + upsert).
- **Newer export of the same device:** its rows replace that device's rows for the covered range; older exports
  don't overwrite newer data.
- **Import onto the same device id** (e.g. restoring a backup after reinstalling, before any new ingestion): rows
  merge into this device; ingestion later replaces only days the OS still has.
- **Import contains this device's own rows:** never overwrite local rows (the local data is authoritative).
- **Mirror folder deleted or permission revoked** (another app, SD card removed): error state, no crash, no data loss.
- **Sync app uploads mid-write:** tmp + rename + manifest-last; readers verify hashes.
- **Export during ingestion:** both use the repository lock, so the export is a consistent snapshot.
- **Large history:** stream months (no full in-memory copy); 5 years of typical use is about 365k rows.
- **Format version too new** (exported by a newer app): refuse with "Update Taskmonium to import this file".
- **Retention (DATA-02) with a mirror configured:** never delete sessions that haven't been mirrored yet.

## Test plan
- `core:portability`: round-trip, golden files (v1 sample in `docs/schemas/v1/`), unknown fields/columns ignored,
  CSV escaping (package names are safe; labels in JSON), hash verification.
- `MigrationTest` 1 → 2 (device_id backfilled, unique index, uids generated).
- Ingestor test: imported rows survive ingestion (device filter).
- Import idempotency: import twice → same row counts; newer-export-wins.
- Instrumented on the Pixel 9: SAF export to Downloads, mirror to a local folder, revoke permission → error state.
- Manual DATA-13: Google Drive export, a synced folder, re-import on a second phone (see TESTING.md devices).
- **Restore runbook DATA-18 on the Pixel 9:** export → uninstall → reinstall → import → the next refresh preserves
  restored sessions and today isn't double counted; import the same file twice (no change); restore on a second phone.
- DATA-03: Android Auto Backup restore and device transfer (new-phone setup), compared with the manual result.

## OS-managed backup vs "local only" (DATA-17)
`app/src/main/res/xml/data_extraction_rules.xml` currently includes the database and preferences in **both** Google's
cloud backup and device-to-device transfer. That's convenient, but it means an OS-managed copy exists in the user's
Google account. If "local" should mean *no cloud copy*, drop `database` from `<cloud-backup>` and keep it in
`<device-transfer>`. A user-facing toggle would need a custom `BackupAgent`, since the XML rules are static.
**Decided 2026-11-30: keep both** (cloud backup + device transfer) as the safety net. Revisit after the backup
folder (DATA-07) exists. Recorded in ADR-0012.

## Relationship to sign-in
No account is needed for anything in this feature. Restoring data always works from a backup file. Google sign-in
belongs only to a future hosted feature (Phase 2 SYNC/WEB, [account.md](account.md)), and even then, signing in
establishes identity only: restoring still needs a backup file or the sync service, and direct Google Drive access
would need its own authorization.

## Open questions
- Should imported devices' sessions count toward goals and limits? Proposal: only "This phone" (+ aliases).
- Should the mirror also write a small daily summary file (`daily.csv`: day, package, minutes, opens) for web tools
  that don't want raw sessions? It's cheap and additive to format v1.
- Two-way mirror (read other devices' subfolders automatically from the shared folder = "poor man's sync")? This
  could be a later P3 item built on DATA-07 + DATA-08.
