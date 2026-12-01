# Feature: Goals & limits

> **Since 2026-12-01 (D-5):** the Goals tab is one list for every area (no domain tabs, no summary card, no pages)
> and the editor says "At least" / "At most" with an "Alert me when I get close" switch instead of Limit / Stay under.
> See [DESIGN.md](../DESIGN.md) "Goals", "Goal editor" and "Words we use". The text below is the earlier design.
- **Module:** `feature:goals` (+ a limit-notification worker in `core:work`)
- **Backlog epic:** GOAL
- **Status:** first slice implemented: editor (GOAL-02), progress tab (GOAL-01), overlap regression (GOAL-09), typed
  targets (GOAL-11), App Detail rules (DET-04/05). Open: snapshots (GOAL-10) and history (GOAL-03), Today summary and
  badges (GOAL-04/05), notifications (GOAL-06). Read ADR-0009.

## Goal
Decide how much time you want to spend, per app, per category or in total, and get told when you're close or over.
Also support positive goals ("at least 15 min of Duolingo").

## Two domains: screen time and fitness (FIT-12/13/14, implemented 2026-11-30)
Goals are split into **Screen time** and **Fitness**, on screen and in the code
([fitness.md](fitness.md), ADR-0015):

| | Screen time | Fitness |
|---|-------------|---------|
| Goals tab | tab "Screen time": summary, Limits / Goals / Not active today / Paused | tab "Fitness": summary, Goals / Not active today / Paused |
| Targets | app, category, all screen time | steps; minutes or sessions of Walking & hiking, Cycling, or any tracked activity |
| Types | At least, Limit, Stay under | At least (v1) |
| Amount | minutes | the metric's unit (steps, minutes, sessions) |
| Data | usage sessions, refreshed from the usage log | `fitness_hourly` and `activity_sessions`, synced from Health Connect |
| Evaluator | `EvaluateUsageRulesUseCase` | `EvaluateFitnessRulesUseCase` |
| Notifications | limit 80 % / 100 %, goal reminder; channels "Limits", "Goal reminders" | goal reminder, optional "Goal reached"; channel "Fitness reminders" |

Shared: the `usage_rules` table (new `metric` column, default `SCREEN_TIME`, and `target_activity`), periods, active days, on/off, uid,
`RuleNotificationPlanner` and its sent log, the shared editor sections (period, days, on/off) and the progress row.
`ObserveRuleProgressUseCase` merges both evaluators and tags each item with its domain. The background check
refreshes only the domains that have enabled rules, and a failed refresh silences only that domain.

## Rule types
| Type | Meaning | Statuses |
|------|---------|----------|
| `LIMIT` | Don't exceed X min/day. Notifies (GOAL-06), may enforce (GOAL-07) | ON_TRACK → WARNING (≥ 80 %) → EXCEEDED (≥ 100 %) |
| `MAX_GOAL` | Try to stay under X (soft, no interruptions) | same as LIMIT, no notifications by default |
| `MIN_GOAL` | Reach at least X | ON_TRACK → REACHED |

Targets: `App(packageName)`, `CategoryTarget(id)`, `TotalScreenTime`. Active days: any subset of Mon–Sun (daily rules).

**Periods (GOAL-12, decided 2026-11-30):** a rule's amount is for its period: **every day**, **each week** (week
setting), **each month**, or **custom dates** (at most a year). Rules are independent, so a low daily goal ("German
learning ≥ 15 min a day") and a higher weekly one ("≥ 10 h a week", above the daily average) work together: a light
day can be made up later in the week. Progress counts from the window's first local midnight to now; a goal over
several days shows "about X a day for N days" (what's left ÷ days left, today included). Custom dates outside their
window show "Starts 1 Dec" or "Ended". Today's summary and row badges stay daily.

**First version = progress and warnings.** The Goals tab replaces the placeholder with a rule editor (GOAL-02) and a
daily progress view (GOAL-01), reusing the existing evaluator (minimum goals, maximum goals, limits, active weekdays).
App blocking is a separate, later feature (GOAL-07, ADR-0009).

## Notifications (GOAL-06 / GOAL-08, decided 2026-11-30)
Phone notifications only; nothing is blocked (GOAL-07 stays optional). `RuleCheckWorker` runs every 15 minutes:
it refreshes usage, evaluates the rules and posts what `RuleNotificationPlanner` returns. Nothing is sent without
enabled rules, without usage access, or after a failed refresh (stale numbers could say "not started" wrongly).

| Rule | When | Text |
|------|------|------|
| Limit (LIMIT) | Once at 80 % and once at 100 % per window (day, week, month, dates); both crossed between checks → only "reached" | "YouTube: 48m of 1h 00m today" / "12m left before your limit." · "Limit reached: YouTube" / "1h 05m used today. Your limit is 1h 00m." |
| Stay under (MAX_GOAL) | never | — |
| Goal (MIN_GOAL), not reached | Once a day at a random time 10:30–18:30, fixed per rule and day; a delayed check still sends until 19:30 | Not started: "Time for German learning" / "You haven't started German learning today. Your goal is 2h 00m." In progress: "German learning: 1h 15m of 2h 00m" / "Only 45m left to reach today's goal." Longer periods add the pace: "about 1h 40m a day for 5 days". A short motivational line ends each reminder. |

Sent notifications are recorded in DataStore `notifications` (keys `uid|warn|windowStart`, `uid|over|…`,
`uid|remind|day`, pruned after 40 days; excluded from backup). Channels: "Limits" and "Goal reminders". The Goals
tab shows "Notifications are off" with Allow (Android 13+ prompt, then app notification settings).

## Overlapping rules (GOAL-09, DET-05)
App, category and total rules are **evaluated independently**, so the same minutes count toward every rule that
covers them. That is how `EvaluateUsageRulesUseCase` already sums usage per target; GOAL-09 adds the explicit test
and UI.

Example: *Social* limit 60 min, *Instagram* limit 20 min (Instagram is in Social), total limit 3 h.
After 15 min of Instagram + 30 min of WhatsApp (also Social):

| Rule | Used | Status |
|------|------|--------|
| Instagram ≤ 20 min | 15 min | ON_TRACK (75 %, warning starts at 80 %) |
| Social ≤ 60 min | 45 min | ON_TRACK (75 %) |
| Total ≤ 3 h | 45 min | ON_TRACK |

At 17 min of Instagram, Instagram reaches WARNING (85 %) while Social is still on track. App detail lists **all**
rules that apply to the app (its own, its category's, total) with their progress and highlights the nearest threshold
(DET-05). Notifications (GOAL-06) name the rule that triggered ("Social: 48 of 60 min").

## History & editing (ADR-0013)
- Daily results are **snapshotted** (`rule_day_results`, GOAL-10) at the end of each day; history and streaks
  (GOAL-03) read the snapshots only.
- Editing a rule or recategorizing an app changes today onward, never past results.
- Rule targets get typed columns with a foreign key to categories (GOAL-11). Deleting a category deletes or disables
  its rules in the same transaction (CAT-07).

## Screens & states
| Screen | States | Notes |
|--------|--------|-------|
| Goals tab | Empty (explainer + "Add"), Success | Card per rule: target icon/name, progress bar (UsageColors), "25m of 30m" |
| Edit rule sheet | — | Target picker, type segmented button, minutes (presets 15/30/60/120 + custom), weekday chips |
| History (GOAL-03) | — | Calendar of respected/exceeded days, current streak |

## Data
- `usage_rules` table, schema v2 (GOAL-11, done): typed targets `target_package` / `target_category_id`
  (FK → categories, SET NULL), rule `uid` (shared with DATA-06), `target_label`; `MIGRATION_1_2` rebuilds the table
  and turns rules with a missing category into disabled drafts.
- `UsageRuleRepository` validates on save (`UsageRule.problems()`: 1–1440 min, ≥ 1 day, enabled ⇒ target) and assigns
  the uid. A category draft maps to `RuleTarget.NoTarget` and is never enabled.
- `EvaluateUsageRulesUseCase(clock)`: the viewing-zone day of the clock with the usage screen's clipped non-hidden
  app totals; disabled rules come back as `PAUSED`; overlap regression (GOAL-09) done.
- Still to come (GOAL-10, its own migration): `rule_day_results` snapshots.
- Notification de-duplication: DataStore key per (rule, threshold, day) (GOAL-06).

## Navigation
Tab; App detail "Set a limit" → edit sheet prefilled (DET-04).

## Permissions / platform APIs
- GOAL-06: `POST_NOTIFICATIONS` (runtime, ask when the first LIMIT rule is created), notification channel "Limits".
- GOAL-06b: one-time WorkManager work with initial delay = remaining time.
- GOAL-07 (optional): `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE`, `SYSTEM_ALERT_WINDOW`. Play
  declaration needed.

## Edge cases & errors
- Rule edited mid-day: re-evaluate immediately; don't re-notify thresholds already notified today.
- Target app uninstalled: rule kept (shows "not installed") until deleted.
- Category deleted: the user chooses to delete or disable its rules, in the same transaction (CAT-07, categories.md).
- App moved to another category mid-day: today's category rule progress changes immediately; past snapshots don't.
- App marked **Do not track**: rules targeting it are erased with it (listed in the confirm dialog). **Total-time**
  rules still include its minutes (through Other's daily totals); **category** rules don't (it has no category any
  more). Past snapshots keep their numbers.
- Usage access revoked: rules can't be evaluated, so show a banner instead of "on track".

## Test plan
Evaluation tests (done) + overlap test (GOAL-09); snapshot test (editing a rule doesn't change yesterday's result);
ViewModel tests; worker test with work-testing (threshold crossing → exactly one notification).

## Open questions
- "5 more minutes" snooze semantics for GOAL-07 (once per day? per open?).
- ~~Fitness reminder window~~: decided 2026-11-30, fitness reminders use the same 10:30–18:30 window
  ([fitness.md](fitness.md#open-decisions)).

## Implementation (2026-11-30)
| Piece | Where |
|-------|-------|
| Progress with names | `ObserveRuleProgressUseCase(clock)` (core:domain) → `RuleProgressItem(progress, RuleTargetInfo)` |
| Goals tab | `GoalsViewModel` / `GoalsScreen`: summary, Limits / Goals / Not active today / Paused, no-access and stale banners |
| Editor | `RuleEditorRoute(ruleId, packageName, categoryId)` → `RuleEditorViewModel` / `RuleEditorScreen` |
| Shared UI | core:ui `RuleProgressRow`, `RuleTargetIcon`, `ruleAmountText`, `activeDaysText`, `statusText` |
| App Detail | "Goals & limits today" (DET-05) with "Nearest limit", "Add a goal or limit for this app" (DET-04) |
| Category detail | the category's rules and "Add a goal or limit for this category" |

Details decided while implementing:
- Rules always show **today** (viewing zone), also on App Detail while it shows another period.
- Status colors: green on track or reached, amber from 80 %, red over a cap; a minimum goal in progress uses the
  primary color and says how much is left ("1h 20m to go").
- Without usage access the rows show "Not measured" and no bar, so missing data never reads as zero use.
- The editor keeps the target's current name as `target_label`, shown if the app is uninstalled or the category deleted.

## Acceptance before shipping

- GOAL-09 covers independent evaluation at app, category and total levels. DET-05 demonstrates the overlapping rules in the UI. Preserve exact boundary tests around 80% and 100%. A fixed limit reaches its threshold at equality; MAX_GOAL uses the same boundary unless a later product change explicitly distinguishes it.
- GOAL-02/11 validates scope, target, 1–1440 minutes and nonempty active days on save. A category deletion can disable a rule and clear its FK while preserving its identity as a retargetable draft. Enabled rules always have valid targets.
- Explicit app goals in the first version use the same tracked, non-hidden daily population as the evaluator. Explain Hide's effect in App Detail and rule UI. App/category rules exclude reduced daily data. Total rules include retained daily totals in daily evaluation once DNT ships. Unavailable or unverified usage is not zero; show an unknown/stale state.
- GOAL-10 resolves the rule and membership effective for the closed day, even if ingest runs late or settings change first. Preserve prior results through later edits/deletion. Specify timezone and missed-day handling with fixtures before displaying streaks.
