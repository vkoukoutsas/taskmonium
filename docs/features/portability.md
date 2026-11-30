# Feature: Data portability (export, mirror folder, import)

- **Module:** `feature:portability` (UI), `core:portability` (format), `core:work` (mirror and backup scheduling)
- **Backlog epic:** DATA (DATA-01, 04–16)
- **Status:** manual archive and mirror features are planned. Android backup/transfer already configured; current restore verification starts in M1. Decision: [ADR-0012](../adr/0012-data-portability.md).
  Format: [EXPORT_FORMAT.md](../EXPORT_FORMAT.md).

## Goal
Your usage history shouldn't be locked inside the app's private storage. Make it:
1. **Backed up** where you choose (local folder, SD card, Google Drive, any cloud app with a document provider),
2. **Reusable** by other tools: a future web platform, spreadsheets, scripts, in an open documented format,
3. **Movable** to another phone or build (old phone → new phone, debug → release) without losing history,

while the app itself stays **offline** (no INTERNET permission, ADR-0004). The user's chosen storage provider or sync
app does any cloud transfer. **Room stays the live database**; exported files are copies.

## Delivery order
1. **Current OS path (M1):** DATA-03 verifies cloud backup and device transfer with populated v1 history and absent checkpoint. TRK-14 protects retained data during first refresh. DATA-17 keeps the OS policy.
2. **Phase A, manual:** DATA-04/05/06 plus export, import, Settings, minimum same-phone recovery (DATA-09a) and the DATA-18 runbook. Include DATA-16 if archives contain categories/rules.
3. **Phase B, automation:** mirrors, weekly archives, optional device aliases/filters and provider guide after Phase A passes.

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

## Data and import contract

- **Provenance (DATA-06):** use stable recording source for each session and stable category/rule IDs. Resolve v1 active history and restored copies separately during migration. Unknown origin stays protected. Choose the migration version after ordering DNT and GOAL schema work and test populated upgrades (INFRA-14).
- **Refresh safety:** replace only rows from the authoritative local source over sufficiently observed periods. Preserve restored, imported and uncertain historical rows. Document coverage assumptions and prove the first nonempty refresh is safe.
- **Same-phone recovery (DATA-09a):** identify reinstall or debug → release in the preview, reconcile duplicated coverage, and retain valid non-overlapping history even on the same calendar day. Device aliases for managing past/concurrent phone timelines remain optional Phase B (DATA-09).
- **Import boundary (DATA-08/16):** stage size, parse, format, manifest, hashes, identities, coverage and metadata checks before live writes. Apply one transaction coordinated with ingestion. Imported archives can supersede that source's previous records only within declared and verified coverage. Preserve authoritative local rows, unknown coverage and local settings conflicts. Show conflicts and retained history in the preview/report. A failed or cancelled import leaves live data intact.
- **Export consistency:** take a stable read snapshot while ingestion runs. Stream large archives. Keep device label, provider permissions and backup preferences separate from recorded source identity.

## Not-tracked apps (DNT-09)

Honor local data-reduction rules and cutoff at every write. Import may reduce incoming detail only where daily totals are allowed; exclude-all never restores totals. Keep supported historical eras distinct after Track again. Mirror rewrites every affected month after conversion; older standalone and provider-held copies have a separate lifecycle.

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
- **Reinstall and partial overlap:** require the DATA-09a reconciliation path and preserve authoritative local rows plus valid non-overlapping history.
- **Mirror folder deleted or permission revoked** (another app, SD card removed): error state, no crash, no data loss.
- **Sync app uploads mid-write:** tmp + rename + manifest-last; readers verify hashes.
- **Export during ingestion:** both use the repository lock, so the export is a consistent snapshot.
- **Large history:** stream months (no full in-memory copy); 5 years of typical use is about 365k rows.
- **Format version too new** (exported by a newer app): refuse with "Update Taskmonium to import this file".
- **Retention (DATA-02) with a mirror configured:** never delete sessions that haven't been mirrored yet.

## Test plan
- `core:portability`: round-trip, golden files (v1 sample in `docs/schemas/v1/`), unknown fields/columns ignored,
  CSV escaping (package names are safe; labels in JSON), hash verification.
- Populated migration from every supported schema, including restored v1 and retry-stable identities.
- Ingestor test: imported rows survive ingestion (device filter).
- Import twice, attempt an older archive, reject damaged/oversized input and verify partial overlap, cancellation, category/rule conflicts and refresh immediately after merge.
- Instrumented on the Pixel 9: SAF export to Downloads, mirror to a local folder, revoke permission → error state.
- Manual DATA-13: Google Drive export, a synced folder, re-import on a second phone (see TESTING.md devices).
- **Restore runbook DATA-18 on the Pixel 9:** export → uninstall → reinstall → import → the next refresh preserves
  restored sessions and today isn't double counted; import the same file twice (no change); restore on a second phone.
- DATA-03: verify Android Auto Backup and device transfer separately on disposable installs, with old and recent rows, omitted checkpoint and a short nonempty source log. Re-run after provenance changes.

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
