# ADR-0014: "Do not track" = daily totals only, shown as "Other"

- **Status:** proposed (accept when DNT starts, M2). Revised 2026-11-30 after user feedback: keep per-app daily totals.
- **Date:** 2026-11-30

## Context
The user wants to mark apps as "do not track": no detailed data about them, existing detail erased. They still want
to be able to check whether such an app "took way too much time in a day", and want the UI to stay clean.
**Hide** (DET-02) only filters the display and keeps everything. Android's own usage log can't be changed by an app,
so reduction must happen while reading it.

## Decision (proposed)
1. **Store only one number per not-tracked app per day** (`untracked_daily_totals`: package, day, foreground ms) and
   the list itself (`untracked_apps`). No sessions, opens, times of day, labels, categories or rules.
2. **Reduce at ingestion, in memory:** sessions of untracked packages are summed per day and only the totals are
   written, with the same idempotent whole-day replace as sessions.
3. **Convert in one transaction** when an app is marked: sessions → daily totals, then delete sessions, the `apps` row
   and rules targeting it. A secondary "Erase everything" option deletes the totals too.
4. **Physical erasure:** `PRAGMA secure_delete = ON` + WAL checkpoint, so erased detail doesn't linger in the file.
5. **UI:** all not-tracked apps are one **Other** row, included in total screen time, drillable to per-app daily
   totals. Labels and icons are resolved live from the system, never stored.
6. **No undo** of the erased detail; "Track again" records detail from then on (+ what the OS still has).
7. Exports contain only the daily totals and the list (both opt-out), never detail.

## Alternatives considered
- **Store nothing (original request):** strongest privacy, but you can't investigate a suspicious day, and totals
  no longer match Digital Wellbeing. Kept as the "Erase everything" option.
- **Hourly totals:** would make Other exact in 24 h / 48 h rolling views and the hourly chart, but reveals time of
  day, which is more than the user asked to keep.
- **One anonymous "untracked" total per day:** clean, but loses which app caused a spike.
- **Soft-delete flag on the app row:** keeps all detail stored, which contradicts the request.

## Consequences
+ Clean UI (one row), comparable totals, a way to investigate spikes, while detail is truly gone.
− Other is approximate in rolling 24 h / 48 h views ("≈ whole days").
− Two extra tables and a conversion path; total queries add the Other source.
− Copies outside the app (exported archives, the OS cloud backup until its next run) can't be erased; the dialog says so.
