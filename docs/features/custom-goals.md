# Design and plan: custom goals (CUS epic)

> **Since 2026-12-01 (D-5):** the Goals tab is one list for every area (no domain tabs, no summary card, no pages)
> and the editor says "At least" / "At most" with an "Alert me when I get close" switch instead of Limit / Stay under.
> See [DESIGN.md](../DESIGN.md) "Goals", "Goal editor" and "Words we use". The text below is the earlier design.
- **Status:** decided 2026-12-01 (the owner took the recommended answers to D1–D10); CUS-01–10 implemented the same
  day and JVM-tested. Pending: instrumented `MigrationTest` 4→5 and the device week (CUS-13), after the TRK-09 freeze.
  Deviations from the plan: the Personal tab is always shown (otherwise the first goal can't be added); amount
  texts read "5 of 8 glasses". Decision record: [ADR-0016](../adr/0016-custom-goals-as-rules.md).
- **Backlog:** CUS-01 … CUS-15 in [BACKLOG.md](../BACKLOG.md) (section CUS), milestone MC in [PLAN.md](../PLAN.md).
- **Related:** goal tiles ([goals-tiles-design.md](goals-tiles-design.md)), fitness goals ([fitness.md](fitness.md)),
  notifications (GOAL-06, FIT-14), history semantics ([ADR-0013](../adr/0013-history-semantics-categories-rules.md)).

## Goal

Let the user define their own goals that the phone can't measure, and tick them off by hand:

| Example | Kind | Schedule |
|---|---|---|
| Take vitamin D | done / not done | every day |
| Call mum | done / not done | every week |
| Pay the rent | done / not done | once, due 5 Dec |
| Drink 8 glasses of water | amount (glasses) | every day |
| Read 20 pages | amount (pages) | every weekday |
| Go to the gym 3 times | done, 3 times | every week |
| Read 100 books | amount (books), 1 of 100 | once, no due date |
| At most 3 coffees | amount, stay under | every day |

They appear with the screen-time and fitness goals: the same tiles, hero ring, order, statuses and reminders.

## Approach (recommended): custom goals are rules with manual entries

A custom goal is a `UsageRule` with a new target `RuleTarget.Custom` in a new area `TrackingDomain.CUSTOM`. Its
progress is the sum of entries the user logs, stored in a new table. Everything built on `RuleProgress` keeps working
unchanged: the tiles and ring (GOAL-13/14), sorting and order (GOAL-15/16), the summary, the status colors and the
notification planner (GOAL-06).

The alternative, a separate "habit" feature with its own tables and screens, would duplicate the tiles, ordering,
period windows, statuses and reminders, and would not appear in the Goals summary. Rejected.

### Model (`core:model`)

```kotlin
enum class TrackingDomain { SCREEN_TIME, FITNESS, CUSTOM }

enum class RuleMetric { …, CUSTOM_COUNT(TrackingDomain.CUSTOM, baseUnitsPerAmount = 1, min = 1, maxPerDay = 10_000) }

sealed interface RuleTarget {
    /** CUS-01: a goal the user logs by hand. The name is the rule's targetLabel. */
    data class Custom(
        val kind: CustomKind,          // CHECK (done / not done) or AMOUNT
        val unit: String? = null,      // AMOUNT only: "glasses", "pages"; null = plain number
        val step: Int = 1,             // what one tap on "+" adds
        val icon: String? = null,      // D9: an emoji or a Material icon name
    ) : RuleTarget { override val metric get() = RuleMetric.CUSTOM_COUNT }
}

enum class CustomKind { CHECK, AMOUNT }

sealed interface RulePeriod {
    …
    /** CUS-01: one-off, from [start] until done; [due] = optional last day. Not limited to a year. */
    data class Once(val start: LocalDate, val due: LocalDate?) : RulePeriod
}
```

- **Name:** stored in the existing `targetLabel`, required for custom goals (1–60 characters).
- **CHECK** goals have amount 1 per window by default ("done today"); a weekly CHECK goal may ask for N times
  ("gym 3 times a week"). The UI shows a check box when the amount is 1 and "2 of 3" otherwise.
- **AMOUNT** goals: whole numbers (D7), any unit text, the amount for the whole period.
- **Types:** `MIN_GOAL` (do at least) and `MAX_GOAL` ("Stay under", no notifications) (D6). No hard `LIMIT`.
- **`Once` window:** `start .. due`, or `start .. today` without a due date. Once reached, a one-off goal stays
  reached (D5). After the due day without reaching it, the status is the new `RuleStatus.OVERDUE` (D5).
- `UsageRule.problems()`: a name is required, `NO_TARGET` does not apply, `Once.due` must not be before `start`.

### Data (`core:database`, schema v5)

Additive migration `MIGRATION_4_5`, no rebuild of existing tables:

```sql
-- usage_rules: target_type 'CUSTOM', metric 'CUSTOM_COUNT', period_type 'ONCE' (period_end NULL = no due date)
ALTER TABLE usage_rules ADD COLUMN custom_kind TEXT;      -- CHECK | AMOUNT, NULL for other targets
ALTER TABLE usage_rules ADD COLUMN custom_unit TEXT;
ALTER TABLE usage_rules ADD COLUMN custom_step INTEGER NOT NULL DEFAULT 1;
ALTER TABLE usage_rules ADD COLUMN icon TEXT;
ALTER TABLE usage_rules ADD COLUMN reminder_minute INTEGER; -- D3: minute of the day, NULL = shared window
ALTER TABLE usage_rules ADD COLUMN archived_at INTEGER;     -- D5: epoch millis, NULL = active

CREATE TABLE goal_entries (
    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    uid TEXT NOT NULL,             -- stable identity for export (DATA-06)
    rule_uid TEXT NOT NULL,        -- usage_rules.uid (not the row id: survives restore)
    day INTEGER NOT NULL,          -- local epoch day the entry counts for (can be backdated)
    logged_at INTEGER NOT NULL,    -- epoch millis when it was recorded
    amount INTEGER NOT NULL,       -- > 0
    note TEXT
);
CREATE INDEX index_goal_entries_rule_uid_day ON goal_entries(rule_uid, day);
CREATE UNIQUE INDEX index_goal_entries_uid ON goal_entries(uid);
```

- Entries count for a **day**, not an instant: windows are calendar days, a time-zone change doesn't move an entry,
  and "I took it yesterday" is simple.
- No foreign key to `usage_rules.uid`: deleting a goal deletes its entries in the same transaction in the DAO (D8);
  archiving keeps them.
- `minutes_per_day` keeps holding the amount, as for fitness.

### Repository and use cases

- `GoalEntryRepository` (`core:data`): `log(ruleUid, day, amount, note)`, `undoLast(ruleUid, window)`,
  `setTotal(ruleUid, day, total)` (replaces that day's entries with one entry), `delete(entryUid)`,
  `observeTotals(ruleUids, window): Flow<Map<String, Long>>`, `observeEntries(ruleUid): Flow<List<GoalEntry>>`.
- `UsageRuleRepository`: validation for custom rules, `archive(id)` / `restore(id)`, delete with entries.
- `EvaluateCustomGoalsUseCase` (`core:domain`): like `EvaluateFitnessRulesUseCase`: one totals query per distinct
  window, status from `EvaluateUsageRulesUseCase.status`, `hasData = true` (a logged zero is a real zero), plus
  `OVERDUE` for a `Once` goal past its due date.
- `ObserveRuleProgressUseCase`: combines the third source; `describe()` returns the name, icon and color.
- `LogCustomGoalUseCase`: the single write path for the app, the notification action and a later widget.

### Statuses

| Situation | Status | Tile |
|---|---|---|
| Goal, not reached | ON_TRACK | the area's accent fill |
| Goal reached | REACHED | green fill with a check mark |
| Stay under, 80 % / 100 % | WARNING / EXCEEDED | amber / red |
| One-off past its due day | OVERDUE (new) | red outline, "Overdue by 2 days" |
| Paused, other weekday | PAUSED / NOT_ACTIVE_TODAY | outlined |

`OVERDUE` joins `needsAttention`, sorts with "over limit" in `tileOrder`, and needs a branch in every exhaustive
`when` on `RuleStatus` (tile look, texts, summary, planner).

## UI

### Where (D1): a third Goals tab "Personal"

```
┌────────────────────────────────────────────┐
│ Goals                               ↕   ⋮  │
│  Screen time │ Fitness │ Personal          │  Personal tab always shown
├────────────────────────────────────────────┤
│  3 of 5 done today                          │  summary
│ ┌─────────────┐ ┌────────────────────────┐ │
│ │   ╭─────╮   │ │💊 Vitamin D        [✓] │ │  tile with a quick button
│ │  │ 5/8  │   │ │  Done                  │ │
│ │   ╰─────╯   │ └────────────────────────┘ │
│ │ 💧 Water    │ ┌────────────────────────┐ │
│ │  [ + 1 ]    │ │📖 Pages      12/20 [+] │ │
│ └─────────────┘ └────────────────────────┘ │
│  ── Today ─────────────────────────────── │  list: today's and this week's goals
│  ☐ Call mum          this week             │
│  ── One-off ──────────────────────────── │
│  ☐ Pay the rent      due Fri 5 Dec         │
│  📚 Books            37 of 100             │
│  ▸ Completed (4)                           │  collapsed
│                                      [ + ] │
└────────────────────────────────────────────┘
```

### Logging (D2)

- **Quick button** on every custom tile, on the ring and on each list row: ✓ for a CHECK goal (tap again to undo),
  `+step` for an AMOUNT goal. A snackbar "Logged 1 glass · Undo".
- **Tap** on a custom tile or row opens the **log sheet** (the editor stays one tap further, unlike the other areas,
  where a tap opens the editor):

```
┌────────────────────────────────────────────┐
│ 💧 Drink water                     Edit ✎  │
│        [ − ]     5 of 8 glasses    [ + ]   │
│        Set amount…   ·   Log for yesterday │
│ ── This week ──────────────────────────── │
│  M ● T ● W ◐ T ○ F ○ S ○ S ○   streak 2   │  CUS-11
│ ── Today ──────────────────────────────── │
│  14:20  +1                           ✕     │  entries, delete with ✕
│  11:05  +2                           ✕     │
└────────────────────────────────────────────┘
```

- `−` removes the last entry of the window; "Set amount" writes the day's total.
- TalkBack: the quick button reads "Log 1 glass for Drink water"; the tile's custom action "Log" does the same.

### Editor

One screen like the fitness editor, sections in order:

1. **Name** (required) and **icon** (emoji picker row, D9).
2. **Kind:** "Done / not done" or "An amount" (unit field with suggestions: times, glasses, pages, minutes, km;
   "+" adds 1 unless a step is set).
3. **Goal:** "At least" or "Stay under" (D6), amount with the unit.
4. **Schedule:** Once (optional due date) · Every day (weekday chips) · Every week · Every month · Dates. Reuses
   `RulePeriodSection` with an added "Once".
5. **Reminder:** "Remind me" switch, then "Any time 10:30–18:30" or "At 08:00" (D3). Off by default for "Stay
   under".
6. On/off, and Delete (with the number of entries in the confirmation, D8) or Archive.

### Reminders (D3, D4)

- `RuleNotificationPlanner`: custom MIN_GOAL goals not yet reached get one reminder a day. With a time set, it is
  due from that time (the 15-minute check means up to ~15 minutes late; no exact-alarm permission); otherwise the
  shared random time in 10:30–18:30. `LATEST_SEND` becomes the reminder time + 1 h for a set time.
- One-off goals: a reminder the day before the due day and on it; one "Overdue" reminder the day after.
- Texts in `CustomNotificationTexts`: "Time for Vitamin D", "Water: 5 of 8 glasses. 3 to go.", "Pay the rent is due
  today."
- Channel "Personal reminders"; a tap opens the Personal tab.
- **Action button (D4):** "Done" (CHECK) or "+1 glass" (AMOUNT) on the reminder, handled by a `BroadcastReceiver`
  in `core:work` that calls `LogCustomGoalUseCase` and replaces the notification with "Logged. 6 of 8 glasses."
- No "Goal reached" notification: the user just logged it.

### One-off life cycle (D5)

- Reached: shown as done for the rest of the day, then moves to "Completed" (collapsed, newest first, with "Do
  again", which copies the goal with today as the start).
- Due date passed, not reached: stays in the list as Overdue until it is done, the due date moved, or it is archived.
- Archive hides a goal everywhere (recurring ones too) and keeps its entries; "Archived" is reachable from ⋮.

## Implementation plan

Order of work; each step compiles, passes `spotlessApply detekt testDebugUnitTest :core:model:test`, and is one
commit. Instrumented tests (the v5 migration) are written but run only after the TRK-09 freeze (not before
2026-12-07).

| Step | Items | Changes | Tests |
|---|---|---|---|
| 1 | CUS-01 | `core:model`: `TrackingDomain.CUSTOM`, `RuleMetric.CUSTOM_COUNT`, `RuleTarget.Custom`, `CustomKind`, `RulePeriod.Once`, `RuleStatus.OVERDUE`, validation, `formatAmount` with the unit, period phrases ("by Fri 5 Dec", "until done"). Fix every exhaustive `when` (tile look, status texts, summary, planner, fitness `used`) | model tests: validation, `Once` windows, amount texts |
| 2 | CUS-02 | `core:database`: entity columns, `GoalEntryEntity`, `GoalEntryDao` (totals per window, entries, undo last, delete for rule), schema v5 + exported JSON, `MIGRATION_4_5` registered in `DatabaseModule` | JVM migration-SQL test like v3→v4; `MigrationTest` 4→5 instrumented, pending the freeze |
| 3 | CUS-03 | `core:data`: mappers for the new columns and `ONCE`, `GoalEntryRepository` + test double in `core:testing`, rule validation, delete with entries in one transaction, archive | repository tests with fake DAOs |
| 4 | CUS-04 | `core:domain`: `EvaluateCustomGoalsUseCase`, `LogCustomGoalUseCase`, `ObserveRuleProgressUseCase` combines three sources, `describe()` for Custom, `tileOrder` with OVERDUE | use case tests: windows, Once, overdue, stay under |
| 5 | CUS-05 | `feature:goals`: custom editor (name, icon, kind, unit, step, goal type, schedule with Once, reminder), `RuleEditorViewModel` per domain | editor view model tests |
| 6 | CUS-06, CUS-07 | `feature:goals`: Personal tab, quick button on `RuleTile` / `RuleHeroRing` / rows (`core:ui`, optional `onQuickLog`), log sheet, snackbar undo, sections Today / One-off / Completed | view model tests: log, undo, sections |
| 7 | CUS-08, CUS-09 | `core:domain` planner + `CustomNotificationTexts`; `core:work` channel, reminder time, action receiver, deep link to the Personal tab | planner tests: set time, due day, overdue, no reminder for stay under |
| 8 | CUS-10 | Completed / archived lists, "Do again", archive and restore | view model tests |
| 9 | CUS-13 | Install, use for a week on the Pixel 8 Pro, record in TESTING.md | device |
| later | CUS-11, CUS-12, CUS-14 | streaks and history, export/import with the DATA epic, widget | |

**Affected files (main ones):** `UsageRule.kt`, `Fitness.kt` (TrackingDomain), `RuleTexts.kt`, `PeriodLabels.kt`,
`UsageRuleEntity.kt`, new `GoalEntryEntity.kt` / `GoalEntryDao.kt`, `TaskmoniumDatabase.kt`, `Migrations.kt`,
`DatabaseModule.kt`, `Mappers.kt`, `UsageRuleRepository.kt`, new `GoalEntryRepository.kt`, `DataModule.kt`,
`ObserveRuleProgressUseCase.kt`, new `EvaluateCustomGoalsUseCase.kt` / `LogCustomGoalUseCase.kt` /
`CustomNotificationTexts.kt`, `RuleNotificationPlanner.kt`, `CheckRuleNotificationsUseCase.kt`, `core:work`
notifier and a new receiver (manifest), `RuleTiles.kt`, `GoalsViewModel.kt`, `GoalsScreen.kt`, `GoalTiles.kt`,
`RuleEditorScreen.kt` / `RuleEditorViewModel.kt` / `RulePeriodSection.kt`, new `CustomGoalSection.kt` and
`LogSheet.kt`, `GoalsNavigation.kt` (Personal deep link), docs (`goals.md`, `ARCHITECTURE.md`, `EXPORT_FORMAT.md`
with CUS-12, a new ADR-0016).

**Risks**

- `TrackingDomain` gains a value: every `when` over it, and code that assumes "not screen time = fitness" (Goals tab
  `hasAccess`, notification channels, fitness switch hiding the tabs) must be checked. A grep for
  `TrackingDomain.FITNESS` and `else ->` near domain checks is part of step 1.
- The quick button inside a clickable tile needs its own touch target (48 dp) and must not trigger the tile's click.
- The backup/restore path (DATA) must include `goal_entries` before custom goals are relied on; Android auto-backup
  already includes the database.

## Decisions for the owner

- **D1 – Where:** a third Goals tab "Personal" (recommended), custom goals mixed into the Screen time tab, or a new
  bottom-bar destination. Name: "Personal" (recommended), "Habits" or "My goals".
- **D2 – Tap on a custom tile:** the quick button logs and a tap opens the log sheet (recommended), or a tap logs
  directly with the editor behind a long press.
- **D3 – Reminder time:** optional fixed time per goal, up to 15 minutes late, falling back to the shared 10:30–18:30
  window (recommended); only the shared window; or exact alarms (needs the exact-alarm permission).
- **D4 – "Done" / "+1" action on the reminder:** yes, in the first release (recommended), or later.
- **D5 – One-off goals:** done ones move to a collapsed "Completed" section and a missed due date shows "Overdue"
  until done or archived (recommended); or they end silently on the due day like custom dates do now.
- **D6 – Caps:** goals plus "Stay under" without notifications (recommended); goals only; or hard limits with
  80 %/100 % warnings like screen time.
- **D7 – Amounts:** whole numbers only (recommended: pick a unit like ml instead of 1.5 l), or one decimal place.
- **D8 – Deleting a goal:** deletes its entries after a confirmation that names how many, with Archive offered as
  the keep-everything choice (recommended); or deleting always keeps the entries hidden.
- **D9 – Icon:** an emoji per goal (recommended: no new assets, works in tiles and notifications), a set of
  Material icons, or none.
- **D10 – Streaks and history (CUS-11):** in the first release, or right after (recommended: after, once entries
  exist for a few weeks).
