# ADR-0014: Policies for apps excluded from detailed tracking

- **Status:** product policy selected for planning. Implementation and migration are open.
- **Date:** 2026-11-30
- **Spec:** [Do-not-track apps](../features/do-not-track.md)

## Context

The user wants reduced or erased detail, with optional daily totals for checking use. The app currently offers Hide, which changes reporting and preserves the detail. Android's usage log and external copies have separate lifecycles.

## Decision

1. Offer two persistent policies. **Keep daily totals** removes detail and keeps daily foreground totals. **Erase and exclude** removes totals as well and prevents new usage writes until re-enabled. Keep the identifier and effective cutoff needed to honor the chosen mode.
2. **Track again starts prospectively.** Preserve retained aggregate history and use a cutoff so later ingestion, import or retry cannot restore erased detail. Resolve the partial day without double counting.
3. Apply conversion atomically and coordinate ingestion/import with the current policy before commit. Prove local database and WAL behavior before making erasure claims.
4. **Other** includes retained reduced daily totals. Calendar reports include those totals on their recorded dates. Rolling reports show their approximate whole-day figure alongside exact tracked usage. Daily total rules include Other; categories and app rules use tracked usage.
5. Explain the operation and scope before confirmation. Keep the accepted separate Android backup policy under DATA-17. DNT-09 applies the data-reduction policy to files and import.

## Consequences

The schema must retain policy and cutoff state, and aggregate/data-recovery queries need coordinated tests. Confirm the next Room migration and provenance policy before implementing destructive controls.
