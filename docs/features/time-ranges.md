# Feature: Time ranges & calendar periods

- **Modules:** `core:model` (period model), `core:data` + `core:database` (range queries), `core:domain` (stats),
  `feature:today` (range selector), `feature:appdetail`
- **Backlog epic:** RANGE (RANGE-01..10); supersedes TRK-10, TRK-12, TODAY-04
- **Status:** planned (M2)

## Goal
See usage not only for "a day" but for the windows people actually think in:
- **Rolling, ending now:** last **24 h**, last **48 h**: "how much in the last day or two, right now?"
- **Last 7 days:** today + the 6 previous calendar days (the same span as the 7-day chart on the Day view).
- **Calendar:** a **day**, a **week** ("Week 1, 2026"), a **month** ("September 2026"), a **year** ("2026"), with
  previous/next navigation.

## Period definitions

| Period | Range `[from, to)` (current time zone) | Chart buckets | Navigation |
|--------|----------------------------------------|---------------|------------|
| Last 24 h | `now − 24 h` → `now` | 24 hourly bars | none (always ends now) |
| Last 48 h | `now − 48 h` → `now` | 48 hourly bars | none |
| Last 7 days | midnight 6 days ago → next midnight (today included, so far) | 7 daily bars (today's is partial) | none (always ends today) |
| Day | local midnight → next midnight | 24 hourly bars | ◀ ▶ one day (today's default view; current behaviour) |
| Week | Monday 00:00 → next Monday 00:00, **ISO 8601** numbering (week 1 = the week with the year's first Thursday; can start in late December; some years have week 53) | 7 daily bars | ◀ ▶ one week; title "Week 48 · 23–29 Nov 2026" |
| Month | 1st 00:00 → 1st of next month | one bar per day (28–31) | ◀ ▶ one month; "September 2026" |
| Year | 1 Jan → 1 Jan | 12 monthly bars | ◀ ▶ one year; "2026" |

- "Now" and the zone come from `TimeSource`. DST days have 23 or 25 hours: rolling windows count real hours, and
  calendar days follow local midnights.
- **Week setting (RANGE-09):** ISO (Monday start) by default; "follow my locale" uses the locale's `WeekFields`
  (e.g. Sunday start in the US).
- **Clipping:** a session crossing a range edge counts only its part inside the range
  (`MIN(end_ms, to) − MAX(start_ms, from)`). Sessions are already split at midnight, so only rolling windows and
  hour buckets clip mid-session.

## Stats per period (RANGE-06)
- **Total** screen time and **opens**; **top apps** list for the range (the same row component as today).
- **Daily average** = total ÷ days that *have elapsed and have data*: the current month counts days so far, and days
  before tracking started (or older than the first recorded day) are excluded. Shown as "avg 3h 12m/day".
- **Change vs the previous equivalent period:** last week vs the week before; this month so far vs the same number
  of days of last month; last 7 days vs the 7 days before them. Shown as "−12 %". Hidden when the previous period has no data.
- Partial periods are labelled "so far".

## Screens & states
| Screen | Change |
|--------|--------|
| Usage (Today tab) | Segmented selector `24h · 48h · 7d · Day · Week · Month · Year` above the total card. Title + ◀ ▶ for calendar periods; "Now" chip when not on the current period. Chart and app list follow the range. Default: Day |
| Period picker (RANGE-07) | Tap the title: calendar for days, list of week numbers with date spans, months, years (only those with data) |
| App detail (RANGE-08) | Same selector; chart and stats for that app; sessions list only for 24 h / 48 h / Day (otherwise per-day rows) |
| Empty | "No data for this period. Tracking started on 21 Nov 2026." |

## Data
- New DAO queries, no schema change:
  - per app for `[from, to)` with clipping (WHERE `end_ms > :from AND start_ms < :to`, using the `day_epoch` index
    to bound the scan);
  - per day bucket (`GROUP BY day_epoch`) for Week / Month / 7 d;
  - per month bucket for Year (`strftime('%Y-%m', day_epoch * 86400, 'unixepoch')`);
  - hourly buckets computed in Kotlin from the (few hundred) sessions of the range.
- Performance: a year is about 100k session rows, aggregated by SQL on the indexed `day_epoch`. Target < 100 ms on the Pixel 9.
- Excluded/hidden apps are left out as today.
- **Not-tracked apps** contribute one **Other** row from `untracked_daily_totals` (daily granularity only, see
  do-not-track.md): exact for Day / 7 days / Week / Month / Year. In 24 h / 48 h it shows the totals of the calendar
  days touched, marked "≈ whole days", and is left out of the hourly chart (DNT-10).

## Edge cases
- Week 1 starting in the previous year (e.g. ISO week 1 of 2027 starts on 4 Jan 2027, but week 1 of 2026 starts 29 Dec 2025).
- Week 53 years (2026 has 53 ISO weeks).
- Time-zone change inside a period: calendar bounds use the current zone; sessions keep their recorded `day`.
- Rolling windows when the app hasn't ingested recently: refresh first (as today), then compute.

## Test plan
`UsagePeriodTest` (bounds, labels, prev/next, ISO weeks 1/53, DST, leap years), DAO clipping tests (instrumented),
stats tests (averages over partial periods and missing days), ViewModel tests for selector + navigation bounds.

## Decisions
- **7d = today + the 6 previous calendar days** (confirmed 2026-11-30), not a rolling 168 h window.
- 24 h and 48 h stay rolling windows ending now.
