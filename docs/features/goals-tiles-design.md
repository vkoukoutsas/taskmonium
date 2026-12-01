# Design: goal tiles (GOAL-13 to GOAL-17, proposal, not implemented)

> **Since 2026-12-01 (D-5):** the Goals tab is one list for every area (no domain tabs, no summary card, no pages)
> and the editor says "At least" / "At most" with an "Alert me when I get close" switch instead of Limit / Stay under.
> See [DESIGN.md](../DESIGN.md) "Goals", "Goal editor" and "Words we use". The text below is the earlier design.
- **Status:** designed 2026-11-30. GOAL-13 to GOAL-16 implemented 2026-12-01 with the recommendations below. The
  ring goes to the first running rule in the user's order (GOAL-15, stored in DataStore); without an order, creation
  order, and the tiles sort by urgency. GOAL-17 is open.
- **Inspiration:** the owner likes a tile-grid health dashboard: one large ring and colored tiles whose fill shows
  progress. This is our own design in that style, using Material 3 and our `UsageColors`. No copied branding.

## Goal

Answer "how am I doing today?" for every goal and limit at one glance, replacing the list of rows with bars as the
first thing on the Goals tab. The list stays below for details and editing.

## Layout (per Goals tab: Screen time | Fitness)

```
┌──────────────────────────────────────────────┐
│  ⟳ Updated 22:41                              │  freshness line (sync / ingestion)
├───────────────────┬──────────────────────────┤
│                   │ ┌──────────────────────┐ │
│    ╭───────╮      │ │▓▓▓▓▓▓▓▓▓░░ Steps     │ │  tile: icon, name, big number,
│   ╱  4,235  ╲     │ │  4,235 / 5,000       │ │  background fill = progress
│  │  of 5,000 │    │ └──────────────────────┘ │
│   ╲  steps  ╱     │ ┌──────────────────────┐ │
│    ╰───────╯      │ │▓▓▓▓▓▓▓▓▓▓▓ Cycling ✓ │ │  reached: full fill + check
│   hero ring       │ │  1 of 1 ride         │ │
│                   │ └──────────────────────┘ │
├───────────────────┴──────────────────────────┤
│ ┌──────────────────┐ ┌──────────────────────┐│
│ │▓▓▓░░ Week steps  │ │ ...                  ││  2-column grid for the rest
│ │ 4,235 / 35,000   │ │                      ││
│ └──────────────────┘ └──────────────────────┘│
│                • • •                          │  pages when more than 6 tiles
├──────────────────────────────────────────────┤
│  All goals (existing list, tap to edit)  [+ Add]
└──────────────────────────────────────────────┘
```

### Tile

- Rounded card (24 dp), icon in a darker rounded "pill" on the left, name, one big number, one small line.
- **Fill:** the card background fills left to right with the goal's progress (like a horizontal gauge), a lighter
  shade over a darker base of the same hue.
- **Goals (minimum):** fill grows toward done; reached = full fill in OnTrack green with a check mark.
- **Limits (maximum):** fill grows with use; neutral below 80 %, amber at 80 %, red at 100 % ("Over by 12m").
- **Small line:** remaining text ("765 steps to go", "35m left", "Reached").
- **Paused / not active today:** outlined, no fill, greyed text.
- **No data** (no access, Health Connect off): outlined with "No data", never an empty fill that looks like zero.
- Tap: opens the goal's editor (as rows do now). Long-press: none in v1.
- Accessibility: one spoken summary per tile, as the rows have now ("Steps, 4,235 of 5,000, 765 to go").

### Hero ring

- One large ring for the most important goal of the tab (decision D2), with the number in the middle and the period
  around the arc ("This week", "Today").
- The newest progress since the last open may show as a highlighted segment ("+1,200"), as an optional extra (D5).

### Colors

- Fitness tiles: per group, from the dynamic scheme: steps = tertiary container, walking = secondary, cycling =
  primary. Status overrides (green reached, amber/red for limits) always win, so status stays readable.
- Screen time tiles: the category color for category targets, the app's icon color is not used (too noisy); total
  screen time uses primary.

## Data

No new data. Everything comes from `ObserveRuleProgressUseCase` (`RuleProgress.fraction`, `remaining`, `status`,
`hasData`). New UI code only: `GoalTile`, `GoalHeroRing` (Canvas) in `core:designsystem`/`core:ui`, a tile grid in
`feature:goals`. Screenshot-free; covered by ViewModel tests and a Compose preview set.

## Decisions for the owner

- **D1 – Where:** top of the Goals tab only (recommended), or also a small strip on the Screen time and Fitness tabs?
- **D2 – Hero ring:** which goal gets the ring: the first in your order (you choose by reordering, recommended), the
  one closest to its deadline, or no ring (only tiles)?
- **D3 – Limits in the same grid as goals:** mixed (recommended, sorted by status: over limit first, then nearly,
  then the rest), or two sections "Goals" and "Limits"?
- **D4 – Keep the list under the tiles:** yes (recommended, it holds editing and details), or tiles only with the
  list behind "All goals"?
- **D5 – "Since last open" highlight on the ring:** yes or no (recommended: later).
