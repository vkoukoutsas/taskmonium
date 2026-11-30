# Feature: Do-not-track apps and Other

- **Status:** planned (M2). Product policy below guides implementation. See [ADR-0014](../adr/0014-do-not-track.md) and [backlog DNT](../BACKLOG.md).
- **Modules:** App Detail, Settings, usage reporting, ingestion and Room.

## User choices

| Choice | Retained by Taskmonium | Effect |
|---|---|---|
| Hide from screen time (DET-02) | Full recorded data, preferences, category and any rules | Excludes the app from shown usage. Reversible in Hidden apps (SET-04). |
| Keep daily totals | Package/policy marker and daily foreground totals | Deletes detailed sessions, opens, stored app metadata, assignment and direct rules. Its calendar totals appear in Other. |
| Erase and exclude | Package/policy marker with an effective cutoff | Removes detail and existing daily totals and excludes future usage while the policy is active. |
| Track again | Detail from the confirmed cutoff onward, plus earlier daily totals if they were retained | Normal reporting resumes going forward. No automatic Android backfill can reconstruct erased detail. |

Use **Keep daily totals** as the default confirmation choice. Show affected history, assignment and rules before committing. Explain that the app retains an identifier to honor the policy and that older exports, OS usage logs and backup copies have separate lifecycles.

## UI and reporting

- **App Detail:** confirm the mode and show completion or recovery on failure. Usage-row long-press can expose the same action without changing semantics.
- **Settings:** distinguish Hidden apps from **Not tracked apps**. List current policy and offer Track again or Erase and exclude. Resolve labels live and fall back to package name for uninstalled apps.
- **Other:** roll up only retained daily totals. Allow drill-down to per-app and per-day totals. Calendar summaries and daily total rules include Other; category and app rules use tracked app usage only. Uncategorized is reserved for tracked apps without an assignment.
- **Rolling 24 h / 48 h:** keep the tracked headline, comparison and hourly chart exact. Display Other's whole recorded-day estimate separately and label it approximate. Retained daily totals preserve recorded dates across travel.

## Data and failure behavior

- DNT-01 defines persistent modes and cutoffs alongside the first applicable migration. Preserve enough policy history to prevent old sessions from being recreated on refresh or import, including after Track again.
- DNT-04 atomically writes the policy and reduces or erases the affected rows. Ingestion/import must commit against the current policy. A batch assembled before a conversion may not reinsert erased detail or excluded totals. Define partial-day handoff for Track again so retained daily time and new detail never overlap.
- DNT-05 validates erasure in the configured database/WAL storage with active readers and failure cases. Communicate verified local behavior without promising a schedule for Android or external providers.
- DNT-09 applies the same policy at import/export and mirror writes. For reduced scope, retain only permitted daily totals; exclude-all stays excluded. Rewrite every affected mirror month and explain limits for older archives.

## Acceptance tests

1. Start with a populated v1 fixture. Verify migration and both modes, including direct rules, metadata and category unlinking.
2. Race an in-flight refresh and import with conversion. Verify deterministic retry, transaction rollback and absence of recreated detail or excluded totals.
3. Re-enable tracking mid-day, refresh across the cutoff and import an older export. Verify before/after totals and no restored pre-cutoff detail.
4. Check database/WAL with a controlled fixture, test busy-reader behavior and verify honest destructive confirmation copy.
5. Reconcile calendar totals and Other, check the separate rolling estimate, and validate uninstalled labels and TalkBack.
