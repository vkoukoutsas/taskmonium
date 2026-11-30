# ADR-0012: Data portability through an open file format and user-chosen storage

- **Status:** proposed (accept when M4 starts)
- **Date:** 2026-11-30
- **Relates to:** ADR-0004 (local-only, no INTERNET), which this keeps intact

## Context
History lives in the app's private Room database (`/data/data/<app>/databases`), which only the app can read. The user
wants to back it up to the cloud, reuse it on a web platform, and import it on another device. History older than
about a week exists only in this database (USAGE_TRACKING.md §5).

## Decision (proposed)
1. Define an **open, versioned export format** ([EXPORT_FORMAT.md](../EXPORT_FORMAT.md)): manifest + JSON metadata +
   **monthly session CSVs**, zipped for archives. It's a public contract, independent of the Room schema.
2. Write it only to locations the user picks through the **Storage Access Framework**: a one-shot "Save as" archive,
   and a **mirror folder** updated incrementally after each ingestion (changed months only).
3. **Import** archives or mirror folders idempotently, with every session tagged by `device_id` after a supported migration, and
   **device aliases** to join timelines (old phone → new phone, debug → release).
4. The app stays **offline**. Cloud transfer is done by the storage provider or a sync app the user chose.
5. **Room remains the live database**; files are copies. Manual export/restore ships first, automation second.
6. **Ingestion replaces only authoritative local rows with sufficient event coverage.** Protect restored, imported and uncertain source history.
7. **OS-managed backup (DATA-17, decided 2026-11-30): keep it.** `data_extraction_rules.xml` keeps the DB and
   preferences eligible for Android cloud backup and device transfer. Verify actual recovery under DATA-03. Revisit after the backup
   folder (DATA-07) works: then dropping `database` from `<cloud-backup>` (device transfer only) is an option.
8. **No account required.** Google sign-in only arrives with a hosted feature (ACCT epic, features/account.md), and
   signing in doesn't replace a backup file.

## Alternatives considered
- **Expose the Room file itself** (copy the `.db`): exact, but tied to the internal schema, awkward for web tools and
  not merge-friendly. Kept only as DATA-11 (same-app restore).
- **Google Drive / cloud REST APIs in the app:** seamless, but needs INTERNET, OAuth and an account, which breaks
  ADR-0004 and the "no data collected" Data safety answer.
- **`MANAGE_EXTERNAL_STORAGE` / writing to a fixed public path:** restricted on Google Play; MediaStore files become
  inaccessible to the app after a reinstall.
- **One big JSON file:** simple, but every update rewrites everything (no deltas) and it's slow to parse at 5 years.
- **Parquet / SQLite as the exchange format:** efficient, but heavier to write on Android and less universal than
  CSV. Can be added later as an additive variant.
- **A backend sync (like tastymonium):** real-time multi-device, but operational cost and a privacy trade-off.
  Remains the Phase 2 SYNC epic, only if needed.

## Consequences
+ The intended recovery path covers uninstalls, phone changes and build changes once DATA-18 passes. The open format enables the WEB epic.
+ Still no INTERNET permission and no storage permission.
− A populated migration test is needed for provenance and stable IDs. Confirm the next schema version with INFRA-14.
− Provider differences (e.g. Drive tree access) need testing and user guidance (DATA-13).
− Exported files are sensitive and outside the app's sandbox. Optional encryption (DATA-12) and clear UI warnings.

## Delivery clarification

DATA-03/TRK-14 start with the existing Android restore path. Phase A includes DATA-09a same-phone reconciliation for partial days and installer identity changes. Phase B adds optional aliases and automated mirrors. Source coverage, conflict and retention rules must be explicit before archive import can replace rows.
