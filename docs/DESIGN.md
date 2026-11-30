# Design: screens, navigation, theming

## Principles
1. **One glance answers "how much today?"** The total is the biggest thing on the first screen.
2. **Calm, not shaming.** Neutral colors for usage. Amber and red appear only when the user set a limit (GOAL epic).
3. **Honest numbers.** Never show a number we can't explain: "opens" = sessions after the 2 s merge, and days without
   data say why ("Android only keeps detailed usage for about a week").
4. **Private by default** is stated where the permission is requested.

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

- Bottom navigation bar on phones (Pixel 9), navigation rail on large screens (`NavigationSuiteScaffold`).
- The bar is hidden on Onboarding and AppDetail.
- Switching tabs saves and restores each tab's state, and Back from any tab returns to Today.

## Screens

| Screen | Content | States |
|--------|---------|--------|
| **Onboarding** | Icon, headline, 3 points (what, why the permission, privacy), "Allow usage access" button, hint | granted → auto-continue on return |
| **Today** | Day navigator (◀ Today ▶, "Today" chip on past days); total card (big duration, apps · opens, 7-day bars); app list (icon, name, opens, relative bar, duration) | Loading, NoUsageAccess (with action), Success/empty ("No usage recorded"), refreshing (pull-to-refresh) |
| **Today → Usage (M2)** | Range selector `24h · 48h · 7d · Day · Week · Month · Year`; title + ◀ ▶ for calendar periods ("Week 48 · 23–29 Nov 2026", "September 2026", "2026"); hourly / daily / monthly bars; total, daily average, change vs previous period; long-press row → Hide / Don't track | See [features/time-ranges.md](features/time-ranges.md) |
| **Don't track dialog (M2)** | Destructive confirm: keeps only daily totals (shown under Other); erases sessions, category, rules; secondary "Erase everything"; what can't be erased (exports, OS backup until its next run); no undo | See [features/do-not-track.md](features/do-not-track.md) |
| **Other (M2)** | Last row of the usage list ("Other · 4 apps not tracked · 1h 12m"); tap → per-app daily totals for the range; tap an app → its daily bars. No sessions or hourly view | Included in total screen time |
| **App detail** | Icon + day total + opens + longest; 7-day chart + average; "Hide from screen time" switch; sessions list (start – end, duration), newest first | Loading, Success, "Not used on this day", "No longer installed" |
| **Categories** | (M2) category list with time + color; breakdown chart; tap → apps | placeholder now |
| **Goals** | (M3) rules with progress bars (green / amber 80 % / red 100 %), create/edit sheet | placeholder now |
| **Settings** | Tracking (usage access status → system settings, hidden apps), Data & backup (M4), Appearance (theme, dynamic color), Privacy, About | Loading, Success |
| **Data & backup** (M4) | This device (label), backup folder (status, last written, change/stop), Export now, weekly backups, Import, devices + aliases | No folder / OK / Error ("Choose folder again"); export progress; import preview → report. See [features/portability.md](features/portability.md) |

## Theming
- Material 3. **Dynamic color on by default** (wallpaper colors; minSdk 31 guarantees support).
- Fallback brand scheme: teal primary (`#00696B` / `#4CDADB` dark), amber secondary (`#7B5800` / `#F8BD2A` dark).
- Semantic `UsageColors`: OnTrack green, Warning amber, Exceeded red. They are used only for goals and limits, and
  are independent of the wallpaper so status is always recognizable.
- Durations use the compact form `2h 05m` (`formatDuration`). TalkBack reads `2 hours 5 minutes`.

## Charts
`core:designsystem/BarChart` is drawn with Canvas: rounded bars scaled to the max, with the highlighted bar in full
primary and the others at 45 % alpha. It takes a `contentDescription` summary because the bars themselves aren't
accessible. Category donut chart: DES-05.

## Accessibility (A11Y-01)
- Rows merge descendants with one spoken summary ("Chat, 1 hour 15 minutes, 12 opens").
- Day title is a heading; arrows have content descriptions; disabled when navigation isn't possible.
- To do: font-scale 200 % pass, touch targets on the chart (future: tap a bar to select the day).
