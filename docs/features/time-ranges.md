# Feature: Time ranges & calendar periods

- **Modules:** `core:model` (period model), `core:data` + `core:database` (range queries), `core:domain` (stats),
  `feature:today` (range selector), `feature:appdetail`
- **Backlog epic:** RANGE (RANGE-01..10); supersedes TRK-10, TRK-12, TODAY-04
- **Status:** RANGE-01..09 implemented (M2, 2026-11-30); tests written, first full test run pending.
  Open: RANGE-10 (M3), the not-tracked "Other" row (DNT-10).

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

## Implementation (2026-11-30)
| Piece | Where |
|-------|-------|
| `UsagePeriod`, `PeriodKind`, `TimeRange`, `TimeBucket`, `WeekStart` | `core:model` `UsagePeriod.kt`; titles in `PeriodLabels.kt` |
| Clipped range queries (`observeAppUsageInRange`, `observeTotalInRange`, `observeSessionsInRange`, `observeMonthTotals`) | `UsageSessionDao` → `UsageRepository` |
| Buckets + stats (`PeriodUsage`, `PeriodStats`) | `core:domain` `GetPeriodUsageUseCase` |
| Selection state + navigation bounds (`PeriodSelection`, `PeriodNavigation`) | `core:domain` `PeriodSelection.kt` |
| Selector, navigator, stats summary, chart, picker | `core:ui` `PeriodUi.kt`, `PeriodPicker.kt` |
| Week setting | `UserPreferences.weekStart`, Settings → Tracking → Weeks |

Details decided while implementing:
- **Rolling hourly bars** are 24 / 48 sliding one-hour slots ending exactly now (not clock-aligned), so the bars add
  up to the total; each is labelled with the local hour it starts in.
- **Hour labels** are sparse (0, 6, 12, 18), month-day labels too (1, 8, 15, 22, 29); TalkBack reads the total and
  the busiest bucket instead of every bar.
- **Selection** = kind + a day inside the period (`PeriodSelection`); no day means "the current period", so Day
  stays on "Today" after midnight. Switching kind keeps the place (September → Week = its first week). Stored as one
  SavedStateHandle value (`"WEEK@20415"`), also used as App detail's nav argument.
- **Default kind** = the last kind picked (DataStore `default_period_kind`).
- **Change vs previous:** a running period is compared with the same elapsed length of the previous one (Nov 1 →
  Nov 30 15:00 vs Oct 1 → Oct 30 15:00); rolling windows with the window right before; hidden when that total is 0.
- **Daily average:** shown for 7 d / Week / Month / Year only; divides by days from max(period start, first
  recorded day) to min(period end, today), today included.
- **Picker** offers every week / month / year from the first recorded day to today (not only those with sessions).
- **Week setting** "Follow my locale" uses `WeekFields.of(Locale.getDefault())` (e.g. Sunday start in the US).
  It changes week boundaries, numbers and titles everywhere at once.
