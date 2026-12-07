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
   closes it with a confirmation ("Goal saved") on the screen underneath.

## Navigation

```mermaid
flowchart LR
    Splash -->|first run or no access| Onboarding
    Splash -->|otherwise| Today
    Onboarding -->|access granted| Today
    Today -->|tap app| AppDetail
    Today -->|"Allow usage access"| Onboarding
    Settings --> DataBackup[Data & backup]
    Settings --> Diagnostics
    subgraph Tabs
        Today
        Categories
        Goals
        Settings
    end
```

**Two areas (FIT-10, implemented 2026-11-30, option A):** the bottom bar becomes **Screen time · Fitness · Goals ·
Settings**. Screen time is today's Today tab with Categories inside it ("Apps · Categories"). Fitness is new.
Settings gets a Health Connect section. See [features/fitness.md](features/fitness.md). Goals had top tabs
"Screen time | Fitness | Personal" until D-5 Direction B (2026-12-01): it is now one list for every area.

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
| **Goals** (D-5 Direction B) | One list for every area, no domain tabs: the ring for the first running goal and tiles for every other running goal in one grid (user order, else most urgent first; no pages); then "Not today & paused (n)" and "Completed (n)", both collapsed. Banners only for areas that have goals. ⋮ → Archived goals; ⇅ → order. "Add" opens a sheet per area: "Your own … goal" plus examples | Loading; empty ("No goals yet" with examples from every area); no usage access or Health Connect: that area's tiles say "No data yet" |
| **Goal editor** (D-5 Direction C) | A summary line naming every setting ("At most 1h 00m a day · alerts at 80 % and 100 %"); what it is for; At least / At most + "Alert me when I get close"; how often; amount; "More options" (days, Paused, a personal goal's aim and "+" step, reminder), open when one of them is set | New, editing, missing target (paused draft), validation errors |
| **Fitness** (MF) | Range selector, chips (Steps · Walking & hiking · Cycling), total, average and change, chart, fitness goals, activities → Activity detail, sync status | Not installed / needs update, not connected, partial permissions, importing history, no data, background off, disconnected, ready. See [features/fitness.md](features/fitness.md) |

| **Settings** | Tracking (usage access status → system settings, hidden apps), Health Connect (MF), Data & backup (M4), Appearance (theme, dynamic color), Privacy, About | Loading, Success |
| **Data & backup** (D-2) | "Back up now" (system file picker, a copy of the whole database), "Restore from a backup" (checks the file and shows schema, days, sessions and goals before asking), copies kept on this phone (before an upgrade, before a restore, damaged) with Save / Restore, database size | Damaged-database notice; working; restore check failed; restart after restore. The planned M4 version (open export format, backup folder, weekly backups, import with merge) is in [features/portability.md](features/portability.md) |
| **Diagnostics** (D-4) | Exit reasons, crashes kept on this phone (class names and code lines only), last run of each background job, standby bucket, database size, safety copies; "Share report" (share sheet, plain text); "Clear" | Loading, ready |

## Words we use (UX-11, D-5)

Check new copy against this list.

| Say | For | Not |
|---|---|---|
| goal | anything the user sets on the Goals tab, of any area | rule, target, cap |
| At least / At most | the two aims; "At least 8,000 steps a day", "At most 1h 00m a day" | Minimum, Stay under, Limit (as a type) |
| Alert me when I get close | the switch on an "At most" goal that sends notifications at 80 % and 100 % | Hard limit |
| limit | only an "At most" goal with alerts on, in running text and notifications | for goals without alerts |
| Paused | a goal switched off; it keeps its log | Disabled, Off, Inactive |
| Done / Reached | a goal met for its period | Evaluated, Satisfied |
| Not today | a goal whose days don't include today | Not active today |

Confirmations name the object: "Goal saved", "Goal deleted". The code keeps its own names (`UsageRule`, `LIMIT`,
`MAX_GOAL`, `MIN_GOAL`); only user-visible text follows this list.

## Theming
- Material 3. **Dynamic color on by default** (wallpaper colors; minSdk 31 guarantees support).
- Fallback brand scheme: teal primary (`#00696B` / `#4CDADB` dark), amber secondary (`#7B5800` / `#F8BD2A` dark).
- Launcher icon (DES-03): a goal ring three-quarters full in amber around a white check, on teal. Vector layers in
  `app/src/main/res/drawable/ic_launcher_*.xml` (foreground, themed monochrome) inside the 66 dp safe circle; the
  512 px store icon `fastlane/metadata/android/en-US/images/icon.png` is drawn from the same shapes.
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
