# Day cutoff (SET-05)

- **Status:** behavior defined 2026-12-07 (A-SET-05). Not implemented.
- **Backlog:** SET-05 (P3, L)

## Problem

Night owls want 00:30 on Saturday to count for Friday. Today every day starts at local midnight: sessions are split
there, Day views, daily goals, streaks and the "today" clock all roll over at 00:00.

## Setting

Settings › Display › "Day starts at": **00:00 (default), 01:00, 02:00, 03:00, 04:00, 05:00 or 06:00**. Whole hours
only, so hourly fitness buckets and hourly chart bars still line up with day boundaries. With 00:00 nothing changes.

A **usage day** D with cutoff C runs from D at C to D+1 at C, in the current zone (`TimeSource.zone()`). On DST days it
is 23 or 25 hours, as midnight days are today. A cutoff inside a DST gap (02:00 on a spring-forward day) resolves to
the first valid instant after it (`ZonedDateTime.of` behavior).

## Rules

| Area | Behavior |
| --- | --- |
| **Storage** | Unchanged. Sessions stay split at **calendar midnight** and keep their calendar `day`. No migration. The cutoff is a way of viewing the data, not a different way of storing it. |
| **History views** (Day, Week, Month, Year, charts, App and Category detail) | Days are usage days, computed from instants: a Day view is the instant range [D+C, D+1+C). Sessions crossing C are clipped at query time, as rolling windows (RANGE-11) already do. Changing the cutoff re-buckets **all** history the same way, since nothing is stored per cutoff. Weeks and months are runs of usage days (the week of Mon–Sun starts Monday at C). |
| **Rolling views** (24 h, 48 h, 7 d) | Unchanged: they are instant ranges already. |
| **"Today" and the clock** | `ClockSnapshot.today` is the usage day containing now. The midnight tick becomes a cutoff tick. Before C, "today" is still yesterday's date. |
| **Daily goals and limits** | Windows are usage days. Notifications, predicted checks and "reached" use the same window. |
| **Stored goal results, streaks, achievements** | Results are final once stored and are **not** recomputed when the cutoff changes. Windows finalized after the change use the new cutoff. A change never rewrites a streak. On the day of a change, the window that is open at the moment of the change keeps its old start and ends at the new boundary (it may be up to 6 h shorter or longer, once). |
| **Custom goal entries** | A log gets the usage day it was made in (a 01:30 log with C = 03:00 counts for yesterday). Back-dated logs pick a date, as today. Stored entries keep their day. |
| **Fitness** | Hourly steps and activity sessions are bucketed into usage days by instant, like sessions. Health Connect sync windows are unchanged (they are instant-based). |
| **Kept daily totals ("Other", DNT "keep daily totals")** | They have no instants, so they stay on their **calendar** date and are marked approximate in a Day view whose cutoff is not 00:00, as rolling views already show them. |
| **Do-not-track cutoffs** (ADR-0014) | Instant-based already; unaffected. |
| **Retention** (DATA-2) | Counted in **calendar** days on the stored `day`, as today; the cutoff doesn't move what is deleted. |
| **Export and backup** | The export format stays calendar-day based (`sessions.day` = calendar day, EXPORT_FORMAT unchanged). The manifest gains an informational `dayCutoffHour` so another tool can rebuild usage days; readers ignore it. The DataStore setting isn't in backups (A-DATA-2), so a restore starts at 00:00 until set again. |
| **Import** | Unaffected: stored data is calendar-based on both sides. |
| **Quick Settings tile, widgets, reminders** | Follow "today" (usage day). Reminder times stay wall-clock times; a 01:00 reminder with C = 03:00 belongs to the previous usage day. |

## Implementation outline (for the estimate)

1. `DayBoundary(cutoffHour)` in `core:model`: `usageDay(instant, zone)`, `range(day, zone)`. Every `atStartOfDay(zone)`
   and `LocalDate.now`-style call goes through it (grep shows them in `core:domain`, `core:data` queries, `core:work`).
2. `UsagePeriod.range(...)` and `ClockSnapshot` take the boundary; the clock's midnight tick uses it.
3. Day-based DAO queries that filter on the stored `day` column switch to instant ranges with clipping where a
   cutoff is set (`GetPeriodUsageUseCase`, category and app detail, rule evaluation).
4. `GoalEntry` day assignment, rule windows, finalization (`FinalizeRuleResultsUseCase`) and the predicted check.
5. Setting UI and DataStore key; manifest field.
6. Tests: a session 23:30–01:30 under C = 0 and C = 2; DST days with C = 2; a cutoff change mid-window; streaks
   untouched; export unchanged.

Estimate: L (about 3–4 days with tests). The riskiest part is step 3: every day-column query needs an instant-range
twin, and the ingestion's "recompute from the start of the last run's day" must stay on calendar days.
