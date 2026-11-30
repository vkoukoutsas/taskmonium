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
