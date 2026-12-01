# ADR-0004: Local-only, Room as the source of truth, no INTERNET permission

- **Status:** accepted
- **Date:** 2026-11-30

## Context
Usage data is sensitive. It's for one person on one phone. The OS deletes its raw event log after a few days, so the
app must keep its own history.

## Decision
- All data lives in Room on the device. Repositories read only from Room; ingestion writes to it.
- The app declares **no INTERNET permission** (no backend, no analytics, no crash SDK).
- Auto Backup includes the database. Export, mirror folder and import (DATA epic, ADR-0012) provide explicit copies
  in an open format, written only to locations the user picks, still without INTERNET.
- `fallbackToDestructiveMigration` is forbidden.

## Alternatives considered
- **Query the OS on every screen:** no history beyond a few days; repeated work.
- **Backend (like tastymonium's Firebase):** multi-device, but a privacy cost and operational work with no current need.

## Consequences
+ Strongest privacy story (Play Data safety: "no data collected"); simple; offline by definition.
− No multi-device view; losing the phone without a backup loses history. − Crash reports only via Play Console vitals.

## Data safety (D-2, 2026-12-01)
- A damaged database is moved into `noBackupFilesDir/db-copies` instead of deleted (RES-01), and the database is
  copied there before every schema upgrade (RES-02). The copies are excluded from Android backup.
- "Back up now" writes a `VACUUM INTO` copy to a file the user picks (Storage Access Framework); "Restore" checks a
  copy, keeps the current data as a copy, replaces the file and restarts. Still no INTERNET permission. The open
  export format (ADR-0012) follows as its own work item.

## Diagnostics (D-4)
Decided 2026-12-01: on-device diagnostics plus Play Console vitals, no crash SDK (RES-04 A).
- An uncaught-exception handler keeps the last 5 crashes in `noBackupFilesDir/diagnostics`; each background job
  records how its last run ended; Android's `ApplicationExitInfo` gives exit reasons (crashes, ANRs, kills).
- Only exception class names and code lines are stored, never messages, because a message could contain an app
  name, a goal name or a health value.
- Settings › Diagnostics shows the report; "Share report" sends it as plain text through the system share sheet,
  only when the user taps it. This updates the consequence "Crash reports only via Play Console vitals".