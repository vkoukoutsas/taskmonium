# ADR-0008: Own sessionizer + idempotent whole-day re-ingestion

- **Status:** accepted
- **Date:** 2026-11-30

## Context
Raw events must become sessions (ADR-0007). Ingestion runs from a worker and from the UI, possibly concurrently,
possibly after long gaps. Sessions cross midnight; sessions are still open when we ingest.

## Decision
- **`UsageSessionizer`**: a pure function implementing the rules in
  [USAGE_TRACKING.md §4](../USAGE_TRACKING.md#4-sessionization-from-raw-events-to-time-in-app) (resume/pause per package,
  screen-off/keyguard close all, orphans start at window start, 2 s merge, split at local midnight).
- **`UsageIngestor`**: recompute **whole days** starting at the day of the last successful run, and **replace** them in
  one Room transaction. Never recompute a day older than 3 days (the OS may have purged it). An empty log never wipes.
  Serialized with a mutex.
- Store **sessions** (not daily totals); totals are SQL aggregates.

## Alternatives considered
- **Append-only incremental ingestion from the last event timestamp:** less work per run, but open sessions and
  midnight crossings need fragile "patch the last row" logic; retries can double count.
- **Store daily totals only:** smaller, but loses opens, longest session and time-of-day.

## Consequences
+ Idempotent, race-safe, trivially retryable; easy to test with hand-written event logs.
− Recomputes up to ~1 day of events each run (milliseconds). − Sessions table grows ~100k rows/year (fine; DATA-02 retention).
