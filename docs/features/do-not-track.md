# Feature: Do-not-track apps ("Other")

- **Modules:** `core:database` (tables + conversion), `core:data` (ingestion, repository), `feature:today` (Other row),
  `feature:appdetail`, `feature:settings`, `core:portability` (later)
- **Backlog epic:** DNT (DNT-01..10)
- **Status:** planned (M2). Decision: [ADR-0014](../adr/0014-do-not-track.md)

## Goal
Some apps aren't interesting enough to track in detail, or are private (banking, health, dating). Marking an app
**Do not track** means Taskmonium keeps **only its total time per day**, nothing else, and erases the detailed history
it already stored. To keep the UI clean, all such apps are grouped in a single **Other** row. You can still open Other
to check whether one of them took too much time on a given day.

## Hide vs Do not track
| | **Hide** (exists, DET-02) | **Do not track** (new) |
|--|--------------------------|------------------------|
| Stored | Everything (sessions, opens, times) | **Only total time per app per day** |
| Existing history | Kept | Converted to daily totals; sessions **erased** |
| Shown in | Nowhere (until unhidden) | One **Other** row; drill down to per-app daily totals |
| In total screen time | No | **Yes** (as Other) |
| Name, category, rules | Kept | **Erased** (name shown live from the system, never stored) |
| Reversible | Instantly, with full detail | "Track again": detail from now on (+ what the OS still has); past days stay totals only |

## What is stored for a not-tracked app
| Table | Content |
|-------|---------|
| `untracked_apps` | package name, date it was marked |
| `untracked_daily_totals` | package name, day, total foreground ms |

Nothing else: no sessions, no opens, no start/end times, no label, no category, no rules.
**"Erase everything"** (secondary button in the dialog, and per app in Settings) also deletes the daily totals,
leaving only the package name in `untracked_apps`, the minimum needed to keep ignoring the app.

## What Taskmonium can and can't erase
- **Can:** its own database and settings; future mirror-folder files (it rewrites them).
- **Can't:**
  - **Android's own usage log.** The OS records every app for Digital Wellbeing. Taskmonium reads it and reduces
    untracked apps to daily totals in memory.
  - **Files already exported.**
  - **Android's cloud backup** until its next run (about daily).

## Screens & states
| Screen | Change |
|--------|--------|
| Usage list (Today tab) | Last row: **Other** · "4 apps not tracked" · total time for the range. Generic icon, no opens shown |
| Other (drill-down) | Per-app totals for the selected range (icon + name resolved live; the package name if uninstalled), sorted by time; tap an app → its daily totals as a bar chart over the range ("Did it take too long on Tuesday?"). No sessions, no hourly view |
| App detail | **Don't track this app** → confirm dialog |
| Usage list long-press | Hide / Don't track |
| Settings → Tracking → **Not tracked apps** | List with "Track again" and "Erase totals" per app; empty state explains the feature |

Confirm dialog (draft):
> **Stop detailed tracking of Instagram?**
> Taskmonium will keep only its total time per day, shown under "Other". It will erase 214 sessions (opens and
> times of day), its category and 1 limit. This can't be undone. Exported files aren't changed, and Android's backup
> updates within about a day.
> [Erase everything] [Cancel] [**Keep daily totals only**]

## Data
- **New tables** (next migration, bundled with GOAL-10/11 or DATA-06, whichever comes first):
  `untracked_apps(package_name PK, since_ms)`,
  `untracked_daily_totals(package_name, day_epoch, foreground_ms, PRIMARY KEY(package_name, day_epoch))`.
- **Conversion (DNT-04), one transaction:**
  1. `INSERT INTO untracked_daily_totals SELECT package_name, day_epoch, SUM(end_ms - start_ms) … GROUP BY day_epoch`
     (skipped for "Erase everything")
  2. delete the app's sessions, its `apps` row and rules targeting it
  3. insert into `untracked_apps`
  4. outside the transaction: WAL checkpoint; `secure_delete` overwrites the erased bytes (DNT-05)
- **Ingestion (DNT-02):** after sessionization, sessions of untracked packages are **summed per day in memory**; only
  those totals are written (replacing days ≥ fromDay, exactly like sessions, so it's idempotent). The `apps`
  metadata refresh skips them.
- **Queries:** day/range totals = sessions (tracked, not hidden) + `untracked_daily_totals` for the "Other" row.
  The Other drill-down reads `untracked_daily_totals` only.
- **Track again (DNT-07):** remove from `untracked_apps`; for days the OS still has, delete that package's totals and
  backfill its sessions; older days keep their totals (shown as a day total without detail in App detail).

## Interactions
- **Total screen time** includes Other, so totals stay comparable with Digital Wellbeing.
- **Goals & limits:** rules targeting the app are erased with it. **Total-time** rules include Other; **category**
  rules don't (untracked apps have no category).
- **Categories:** untracked apps aren't in any category; Categories totals therefore add up to the day total
  minus Other.
- **Time ranges (DNT-10):** exact for Day, 7 days, Week, Month, Year. In rolling 24 h / 48 h views Other shows the
  totals of the calendar days touched, labelled "≈ whole days", and isn't in the hourly chart (no time of day stored).
- **Portability (DNT-09):** exports contain only `untracked_daily.csv` (package, day, ms) and `untracked.json`, both
  opt-out; never sessions or metadata of untracked apps.

## Edge cases & errors
- Untracking an app that's in the foreground during ingestion: the whole run uses the same untracked set.
- Untracking Taskmonium itself: allowed.
- An untracked app that's uninstalled: stays in the list (package name) with its totals until "Erase totals".
- A conversion fails mid-way: the transaction rolls back, nothing changes, and an error is shown.
- Day total of an untracked app crosses a limit you'd like to know about: out of scope (no app rules for untracked
  apps); use Track again.

## Test plan
- Ingestor test: untracked package → only daily totals written, idempotent on re-run.
- Conversion test: per-day totals equal the previous session sums; sessions, `apps` row and rules gone; rollback on
  failure; "Erase everything" leaves only `untracked_apps`.
- DNT-05: pulled DB contains no erased session data (byte search).
- Queries: total screen time = tracked + Other; category totals exclude Other.
- Track again: no day counted twice.

## Open questions
- None currently.
