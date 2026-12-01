# Design: screens, navigation, theming

## Principles
1. **One glance answers "how much today?"** The total is the biggest thing on the first screen.
2. **Calm, not shaming.** Neutral colors for usage. Amber and red appear only when the user set a limit (GOAL epic).
3. **Honest numbers.** Never show a number we can't explain: "opens" = sessions after the 2 s merge, and days without
   data say why ("Android only keeps detailed usage for about a week").
4. **Private by default** is stated where the permission is requested.
5. **Nothing one tap does is final (UX-31).** A one-tap change that removes or hides something (quick log, hide an
   app, remove an app from a category, delete a log entry, restore, do again) shows a snackbar with **Undo**. Dialogs
   are only for deletes that can't be undone (a rule with its log). Saving, archiving or deleting in the rule editor
   closes it with a confirmation ("Limit saved") on the screen underneath.

## Navigation

```mermaid
flowchart LR
    Splash -->|first run or no access| Onboarding
    Splash -->|otherwise| Today
    Onboarding -->|access granted| Today
    Today -->|tap app| AppDetail
    Today -->|"Allow usage access"| Onboarding
    Settings -->|M4| DataBackup[Data & backup]
    subgraph Tabs
        Today
        Categories
        Goals
        Settings
    end
```

**Two areas (FIT-10, implemented 2026-11-30, option A):** the bottom bar becomes **Screen time · Fitness · Goals ·
Settings**. Screen time is today's Today tab with Categories inside it ("Apps · Categories"). Fitness is new. Goals gets top tabs
"Screen time | Fitness". Settings gets a Health Connect section. See [features/fitness.md](features/fitness.md).

- Bottom navigation bar on phones (Pixel 9), navigation rail on large screens (`NavigationSuiteScaffold`).
- The bar is hidden on Onboarding and AppDetail.
- Switching tabs saves and restores each tab's state, and Back from any tab returns to Today.

## Screens

| Screen | Content | States |
|--------|---------|--------|
| **Onboarding** | Icon, headline, 3 points (what, why the permission, privacy), "Allow usage access" button, hint | granted → auto-continue on return |
| **Today** | Range selector, hourly Day chart, separate 7d chart, total and sorted apps | Loading, no access, empty, ready and refreshing; stale, partial and retry states planned in TRK-13/RANGE-12/13 |
| **Today → Usage (M2)** | Range selector `24h · 48h · 7d · Day · Week · Month · Year`; title + ◀ ▶ for calendar periods ("Week 48 · 23–29 Nov 2026", "September 2026", "2026"); hourly / daily / monthly bars; total, daily average, change vs previous period; long-press row → Hide / Don't track | See [features/time-ranges.md](features/time-ranges.md) |
| **Don't track dialog (M2)** | Choose Keep daily totals or Erase and exclude; explain retained policy marker and effects on history and external copies | See [Do-not-track](features/do-not-track.md) |
| **Other (M2)** | Last row of the usage list ("Other · 4 apps not tracked · 1h 12m"); tap → per-app daily totals for the range; tap an app → its daily bars. No sessions or hourly view | Included in total screen time |
| **App detail** | Selected-period total, opens, chart and session or bucket rows; Hide switch | Loading, success, empty, uninstalled; range freshness follow-up RANGE-13 |
| **Categories** | (M2) category list with time + color; breakdown chart; tap → apps | placeholder now |
| **Goals** | (M3) rules with progress bars (green / amber 80 % / red 100 %), create/edit sheet | placeholder now |
| **Fitness** (MF) | Range selector, chips (Steps · Walking & hiking · Cycling), total, average and change, chart, fitness goals, activities → Activity detail, sync status | Not installed / needs update, not connected, partial permissions, importing history, no data, background off, disconnected, ready. See [features/fitness.md](features/fitness.md) |
| **Goals split** (MF) | Top tabs Screen time / Fitness, each with its own summary, sections, banners and editor | Fitness: Goals / Not active today / Paused, Health Connect banners |
| **Settings** | Tracking (usage access status → system settings, hidden apps), Health Connect (MF), Data & backup (M4), Appearance (theme, dynamic color), Privacy, About | Loading, Success |
| **Data & backup** (M4) | This device (label), backup folder (status, last written, change/stop), Export now, weekly backups, Import, devices + aliases | No folder / OK / Error ("Choose folder again"); export progress; import preview → report. See [features/portability.md](features/portability.md) |

## Theming
- Material 3. **Dynamic color on by default** (wallpaper colors; minSdk 31 guarantees support).
- Fallback brand scheme: teal primary (`#00696B` / `#4CDADB` dark), amber secondary (`#7B5800` / `#F8BD2A` dark).
- Semantic `UsageColors`: OnTrack green, Warning amber, Exceeded red. They are used only for goals and limits, and
  are independent of the wallpaper so status is always recognizable. Each has a light-theme and a dark-theme tone
  (`LightStatusColors` / `DarkStatusColors`) with at least 4.5:1 contrast on every M3 surface tone, because they are
  used as small text (UX-04, checked by `StatusColorsTest`).
- Durations use the compact form `2h 05m` (`formatDuration`). TalkBack reads `2 hours 5 minutes`.

## Charts
`core:designsystem/BarChart` is drawn with Canvas: rounded bars scaled to the max, with the highlighted bar in full
primary and the others at 45 % alpha. It takes a `contentDescription` summary because the bars themselves aren't
accessible. Category donut chart: DES-05.

## Accessibility (A11Y-01)
- Rows merge descendants with one spoken summary ("Chat, 1 hour 15 minutes, 12 opens").
- Day title is a heading; arrows have content descriptions; disabled when navigation isn't possible.
- To do: font-scale 200 % pass, touch targets on the chart (future: tap a bar to select the day).

## Next UX checks

SET-03a aligns permission and privacy copy with Android-managed backup. SET-04 gives users a clear unhide route. Keep Other and Uncategorized visually and verbally distinct. Check selections, range boundary states, bar summaries, dialog confirmation, TalkBack and 200% font scaling under A11Y-01.
