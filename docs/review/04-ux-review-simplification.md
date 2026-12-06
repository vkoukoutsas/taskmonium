# 04 — UI/UX review and simplification

- **Reviewed at:** commit `3b77a8c` (0.1.0 + CUS-01..10, CUS-15), 2026-12-01. Review from code and docs only; the app
  was not run. No file other than this one was changed.
- **Progress:** done — covered: navigation/bottom bar, Onboarding (usage access + Health Connect), Today,
  App detail, Categories (+ detail, lightly), Goals tab (tiles, ring, sections, archive), rule editor (all three
  domains), log sheet, Fitness (+ activity detail, lightly), Settings + Health Connect + Hidden apps, notification
  permission/channels/texts, strings/localization, accessibility, font scale, theme/dark mode, motion, large
  screens, widgets/QS tile, core loop, feedback, empty states, M3 conformance; per-screen table; three
  simplification directions; top 5. Findings UX-01..UX-33.
- **Not verified on a device:** everything here is from code; pixel measurements (e.g. header height) are
  estimates from M3 default component sizes. Contrast ratios are computed for the fixed hex values against
  typical M3 surfaces, not measured on screen.

Finding format: see [README.md](README.md). IDs `UX-nn`.

## Findings

### UX-01: Three levels of tabs (bottom bar → Goals domain tabs → sections) for a 4-feature app
- **Severity / value:** high · **Effort:** M
- **Evidence:** `app/.../navigation/TopLevelDestination.kt:35-63` (Screen time · Fitness · Goals · Settings; Fitness
  hidden when "Show fitness" is off); `feature/goals/.../GoalsScreen.kt:257-278` (`PrimaryTabRow` "Screen time |
  Fitness | Personal"); `GoalsScreen.kt:362-371` (sections Limits/Goals or Today/One-off, then Not active today,
  Paused, Completed); `AppNavHost.kt:61-79` (Screen time tab = two routes, "Apps | Categories"); DESIGN.md:28-31.
- **Why it matters:** the user must learn three navigation layers. "Screen time" and "Fitness" appear both as bottom
  tabs *and* as Goals sub-tabs, so the same word means two places. A personal goal (the feature with the most daily
  interaction — quick log) is three taps deep (Goals → Personal → tile), and the domain tab is remembered, so the
  Goals tab opens on whichever domain was last used. Settings occupies a full bottom slot although it is visited
  rarely. The Goals tab also hosts Reorder and Archived as modal *modes* that replace the title ("Order",
  "Archived goals") — a fourth layer.
- **Options:**
  A) Keep 4 tabs, but replace the Goals domain tabs with one list grouped by domain (see Direction B). Removes a
     layer; long lists need filter chips.
  B) "Today · Goals · More": fold Fitness into Today (as a card/section) and Settings into "More" (Direction A).
     Fewest destinations; Fitness power users lose a one-tap tab.
  C) Keep everything; make domain tabs scrollable chips and default to the domain with the most urgent goal.
     Cheapest, does not reduce concepts.
- **Recommendation:** B or A — decide together with the simplification direction below. At minimum move Settings
  out of the bottom bar (top-bar gear on Today) — the M3 guideline is 3–5 *primary* destinations, and Settings is
  not one.
- **Decision needed from the owner:** yes — which IA (see "Simplification directions")?

### UX-02: Today's header stacks five controls before the first number
- **Severity / value:** high · **Effort:** S–M
- **Evidence:** `feature/today/.../TodayScreen.kt:104-121` (TopAppBar "Screen time" + Refresh icon, then
  `ScreenTimeViewSwitch` Apps|Categories), `:173-191` (7 `FilterChip`s `24h · 48h · 7d · Day · Week · Month · Year`,
  then `PeriodNavigator` ◀ title ▾ Now ▶), `:192-196` (refresh banner, TotalCard, RulesSummary);
  `core/ui/.../PeriodUi.kt:49-60` (chips scroll horizontally). DESIGN.md principle 1: "One glance answers 'how much
  today?' The total is the biggest thing on the first screen."
- **Why it matters:** on a Pixel 9 the total (`displaySmall`) starts roughly 260–300 dp down, after app bar (64),
  segmented switch (~48), chip row (~48), navigator (~48). Seven range chips is more than most people use: `24h`
  vs `Day`, `48h`, and `7d` vs `Week` are distinctions only a power user needs, and the row scrolls horizontally so
  `Month`/`Year` are hidden off-screen on a phone. The title also differs between the tab label ("Screen time")
  and docs ("Today").
- **Options:**
  A) Reduce chips to `Day · Week · Month · Year` (calendar periods, ◀ ▶ navigation) and move the rolling ranges
     (24h/48h/7d) into the period picker dialog or an overflow "Rolling" option. Fits on one line, no scrolling.
  B) Replace the chip row with a single dropdown/`SegmentedButton` ("Day ▾") inside the navigator row; ◀ title ▶
     stays. Saves a whole row.
  C) Keep all 7 but move the total card above the chips (chips become a "change range" affordance under the
     number). Least change, principle 1 satisfied.
- **Recommendation:** A + move Apps|Categories into the list as a section toggle (or into Direction A's single
  "Today" screen). Default `Day`. Keep 24h/48h reachable from the picker for the owner's own use.
- **Decision needed from the owner:** yes — are 24h/48h/7d worth a top-level chip each?

### UX-03: Two refresh affordances on Today (icon + pull-to-refresh) and a separate Retry banner
- **Status:** option A done 2026-12-01: the app-bar icon is gone; pull-to-refresh and the stale/failed banner stay,
  and the list has a TalkBack "Refresh" custom action. TalkBack check on the device pending.
- **Severity / value:** low · **Effort:** S
- **Evidence:** `TodayScreen.kt:107-111` (Refresh `IconButton`), `:139-143` (`PullToRefreshBox`), `:192-193` +
  `:248-283` (RefreshStatusRow with "Retry"); Goals repeats it with its own stale banner `GoalsScreen.kt:480-488`.
- **Why it matters:** ingestion runs hourly and on resume (`TodayEvent.Resumed`), so manual refresh is rarely
  needed; three ways to trigger it compete for space and suggest the data is unreliable (against "calm").
- **Options:** A) Keep pull-to-refresh + the banner only when stale/failed; drop the app-bar icon (M3 guidance:
  pull-to-refresh is enough on a scroll list; keep a menu item for accessibility). B) Keep icon, drop
  pull-to-refresh. Accessibility services can't easily pull, so A needs an a11y path (custom action or menu item).
- **Recommendation:** A, with a "Refresh" `customActions` semantics entry on the list or an overflow item.
- **Decision needed from the owner:** no.

### UX-04: Status colors are fixed hex values used as *text* — amber fails contrast, no dark variant
- **Severity / value:** high (accessibility) · **Effort:** S
- **Evidence:** `core/designsystem/.../Color.kt:13-17` (`OnTrack #2E7D32`, `Warning #F9A825`, `Exceeded #C62828`,
  same in light and dark); used as text color in `core/ui/.../AppUsageRow.kt:63-74` ("Near limit"/"Over limit"
  `labelMedium`). DESIGN.md:56-57.
- **Why it matters:** `#F9A825` on a white/near-white M3 surface is ≈1.9:1 (WCAG AA needs 4.5:1 for small text,
  3:1 for graphics). `#C62828` on a dark surface (`#141218`-ish) is ≈3:1, too low for 12 sp text. Status is also
  conveyed by color + a word in rows, but tiles/rings (see UX-?? on tiles) rely more on color. Dynamic color makes
  surfaces vary, so fixed hex values can't be validated once.
- **Options:** A) Define light/dark pairs (e.g. Warning text `#8B5E00` light / `#FFCF5C` dark; Exceeded
  `#B3261E` light / `#FFB4AB` dark, i.e. M3 error tones) and keep the saturated tones only for fills ≥3:1.
  B) Use `colorScheme.error` for Exceeded and a custom `warning` role generated with Material Theme Builder
  (container/onContainer pairs) for chips/badges.
- **Recommendation:** B — status as tonal *containers* (badge chip with onContainer text) reads well in both
  themes and with dynamic color. Add a screenshot test in light+dark.
- **Decision needed from the owner:** no.
- **Status:** option A done 2026-12-01: `UsageColors` follow the theme through light/dark pairs (`#1B5E20`/`#81C784`,
  `#7A5200`/`#FFCF5C`, `#B3261E`/`#FFB4AB`); `StatusColorsTest` checks ≥ 4.5:1 on the M3 surface tones. B's tonal
  containers and a light+dark screenshot test are still open (screenshot tooling is a new dependency).

### UX-05: Bar charts have no values, no axis and fixed-height labels (clip at large font)
- **Severity / value:** medium · **Effort:** M
- **Evidence:** `core/designsystem/.../BarChart.kt:35-72` (bars scaled to max, no gridline/axis, unselected bars
  `primary` at 45 % alpha, `LabelArea = 18.dp` fixed while labels use `labelSmall` in sp); `PeriodUi.kt:173-186`
  (hour labels only 0/6/12/18; month-day labels 1/8/15/22/29); DESIGN.md:68 ("To do: … tap a bar").
- **Why it matters:** without a max/axis value the chart only shows shape — "was 3 pm 10 min or 50 min?" is
  unanswerable. At 200 % font scale `labelSmall` (11 sp → 22 sp) overflows the 18 dp label band and is clipped by
  the Canvas bounds. 45 % alpha primary on dynamic palettes can drop below 3:1 against the card container. TalkBack
  gets one summary sentence only (good baseline) but no per-bar exploration.
- **Options:** A) Add one dashed reference line with its value (max or daily average/limit) + label band sized
  from the measured text height. B) Tap/drag on a bar shows a tooltip ("Tue 24 · 4h 10m") and, for TalkBack,
  expose bars as semantics children (or a "Show as table" link). C) Draw the limit line when a screen-time limit
  exists — ties charts to goals.
- **Recommendation:** A now (S), B+C later (M). Use `onSurfaceVariant`-based inactive bars with ≥3:1 contrast.
- **Decision needed from the owner:** no.
- **Status:** A done 2026-12-06: `BarChart(valueLabel = …)` draws a dashed line at the highest bar with its value
  ("4h 10m", "12,480"), used by the usage charts (Today, App detail, Categories) and Fitness. Both label bands are
  measured from the text, so they grow with the font size. Inactive bars use `outline` (3:1 non-text contrast
  in M3). B (tap a bar, per-bar TalkBack) and C (limit line) remain.

### UX-06: App detail mixes data, settings and goals in one scroll; "Hide" has no confirmation or undo
- **Severity / value:** medium · **Effort:** S
- **Evidence:** `feature/appdetail/.../AppDetailScreen.kt:203-252` order = range chips → navigator → header/chart →
  *Category* row → *Hide from screen time* switch → "Goals & limits today" → Sessions/By day. `:233-243` the row is
  `clickable` and the `Switch` also has `onCheckedChange` (two focus targets; should be one `toggleable` row).
  Hiding removes the app from totals immediately, no snackbar/undo.
- **Why it matters:** the user opens an app to *see* its usage; two configuration rows push sessions below the fold
  and a stray tap on the switch silently changes totals everywhere (the app vanishes from Today, so the user may not
  find it again — the unhide route is Settings → Hidden apps). TalkBack announces the row and the switch separately.
- **Options:** A) Move Category + Hide into a top-bar ⋮ menu ("Change category", "Hide from screen time") and
  keep the screen read-only plus a "Goals & limits" section. B) Keep in place but as one `Modifier.toggleable`
  row + snackbar "Chat hidden · Undo".
- **Recommendation:** A + B's snackbar. Data first, settings in the overflow.
- **Decision needed from the owner:** no.
- **Status:** A + snackbar done 2026-12-01: ⋮ in the App detail top bar holds "Change category" and "Hide from
  screen time" / "Show in screen time"; the header shows category · "Hidden from screen time" · "No longer
  installed" as text; hiding shows "<app> hidden from screen time · Undo". Sessions now follow the header directly.
  No Compose UI test (none exists for this screen); pending on a device: a visual check and TalkBack on the menu.

### UX-07: Section-header style differs per screen
- **Severity / value:** low · **Effort:** S
- **Evidence:** App detail `SectionTitle` = `titleSmall` primary (`AppDetailScreen.kt:350-358`); Goals sections =
  `labelLarge` primary (`GoalsScreen.kt:527-535`) and only Goals marks them `heading()`; Goals summary "Today" =
  `labelLarge` default colour (`GoalsScreen.kt:569`).
- **Why it matters:** small but visible inconsistency; headings without `heading()` semantics can't be jumped to
  with TalkBack heading navigation.
- **Options:** A) One `SectionHeader` composable in `core:designsystem` (style, padding, `heading()`). B) Leave it.
- **Recommendation:** A, together with the other shared components (Banner, Summary card) that are duplicated
  across Today/Goals/Fitness.
- **Decision needed from the owner:** no.
- **Status:** A done 2026-12-01: `SectionHeader` in `core:designsystem` (`labelLarge`, primary, `heading()`) replaces
  the four local versions in App detail, Settings, Fitness, Goals and the rule editor. Shared Banner / Summary card
  still open.

### UX-08: "Apps | Categories" looks like a segmented control but behaves like navigation, and loses the range
- **Severity / value:** medium · **Effort:** S–M
- **Evidence:** `AppNavHost.kt:65-79` (Categories is a separate route pushed with `navigateToCategories`; "Apps"
  pops back); `TodayViewModel.kt:50` and `CategoriesViewModel.kt:81-85` each keep their *own* `PeriodSelection`
  (default `DAY`); `CategoriesScreen.kt:86-105` duplicates the app bar, switch and range controls.
- **Why it matters:** user picks "Week 47" on Apps, taps Categories → sees *today* again. Back from Categories
  returns to Apps instead of leaving the tab, so the "switch" is really a stack push. The duplicated header means
  any change to Today's header (UX-02) must be done twice.
- **Options:** A) One screen, one view model holding the period; "Apps / Categories" is a list-mode toggle below
  the total card (or a `SingleChoiceSegmentedButtonRow`), no route change. B) Share the period through a small
  `ScreenTimePeriodHolder` (activity-scoped or DataStore) and keep two routes. C) Make categories a section on
  Today ("Top categories" card with 3 rows + "All categories") — drops the toggle entirely.
- **Recommendation:** C for simplicity (most users glance at categories, rarely browse them), A if both views must
  stay full-height.
- **Decision needed from the owner:** yes — keep Categories as a peer view of Apps, or demote it to a card?

### UX-09: Category colours are announced as "Color 1…n"; category identity relies on colour dots
- **Severity / value:** low · **Effort:** S
- **Evidence:** `core/ui/.../CategoryUi.kt:106-121` (`contentDescription = "Color ${index + 1}"`, check mark always
  `Color.White` — invisible on light palette entries); dots in lists `CategoryUi.kt:50-57`.
- **Why it matters:** TalkBack users can't tell colours apart; white check on yellow/light swatches is invisible.
- **Options:** A) Name the palette entries ("Teal", "Amber"…) and pick check colour by luminance. B) Allow an
  icon/emoji per category in addition to colour (also helps colour-blind users in charts).
- **Recommendation:** A now; B is a nice-to-have.
- **Decision needed from the owner:** no.
- **Status:** option A done 2026-12-01: swatches are announced by name ("Teal", "Amber"…); the check mark is black
  or white, whichever has the higher contrast on the swatch (`CategoryUiTest`). B open.

### UX-10: The rule editor is one long form with 6–8 sections; the personal-goal variant has ~45 controls
- **Severity / value:** high · **Effort:** M
- **Evidence:** `feature/goals/.../RuleEditorScreen.kt:186-253` (form order), `:265-367` (For / Type),
  `:369-451` (Amount / Days); `RulePeriodSection.kt:57-131` (Period/Schedule); `CustomGoalSection.kt:47-199`
  (Goal / Track it as / Type / Reminder); `RuleFitnessSection.kt:17-54` (What / Count).
  Counted from the code (sections · interactive controls before Save, without dialogs):

  | Domain | Sections (in order) | Controls |
  |---|---|---|
  | Screen time | For (3 chips + app picker *or* category radio list) · Type (3 chips) · Period (4 chips) · Amount (−/+ and ~6 preset chips) · Days (7 chips + 3 shortcuts, daily only) · On | ≈ 27 + N categories |
  | Fitness | What (4 chips) · Count (2 chips, activities only) · Period (4) · Amount (−/+, presets) · Days (7 + 3) · On | ≈ 27 |
  | Personal | Goal (name + "No icon" + 14 emoji chips) · Track it as (2 chips; amount: unit field + 5 unit chips + step −/+) · Type (2) · Schedule (5 chips + due-date buttons) · Amount (−/+, presets) · Days (7 + 3) · Reminder (switch + 2 chips) · On · Save · Archive | ≈ 45–50 |
- **Why it matters:** the most common personal goal ("Take vitamin D every day") needs only a name; the defaults
  (Done/not done, At least, Every day, all days) already fit, but the user must scroll past ~40 controls to reach
  Save at the bottom (no Save in the app bar). Each section has a hint paragraph, so the form is also text-heavy.
  Hint copy changes per chip, which reflows the form while tapping. "Step" ("The + button adds") is an expert
  setting exposed by default.
- **Options:**
  A) Progressive disclosure: show Name (+ icon), "How often" (one compact row: `Every day ▾`) and Amount; collapse
     Days, Reminder, Step, Unit, Type and On into "More options" (expanded automatically when editing a goal that
     uses non-defaults). Save in the top app bar (M3 full-screen dialog pattern) *and* at the bottom.
  B) Template-first: "Add" opens a sheet of templates per domain ("Limit an app", "Less of a category", "Steps a
     day", "Daily habit", "Count something", "One-off to-do"); each template opens a 2–3 field form.
  C) Wizard (step 1 what, step 2 how much, step 3 when). More taps, M3-unusual for short forms; not recommended.
- **Recommendation:** A + the template sheet of B as the entry point (it also replaces the domain tabs' need to
  know the domain before pressing Add). See Direction C.
- **Decision needed from the owner:** yes — accept a "More options" fold (some settings one tap further)?
- **Status:** A done 2026-12-01 (D-5 Direction C): the editor opens with a one-line summary of every setting, then
  what the goal is for, "At least / At most" (+ "Alert me when I get close"), how often and the amount; days, pause,
  reminders, a personal goal's aim and the "+" step are folded into "More options", which starts open when one of them
  is set. "Add" opens a sheet of blank goals and examples per area.

### UX-11: Three goal types with overlapping names: "Limit", "Stay under", "At least" — plus "goal", "rule", "cap"
- **Severity / value:** high · **Effort:** S (copy) / M (model)
- **Evidence:** `core/ui/.../RuleText.kt:19-39` (chip labels "Limit" / "Stay under" / "At least"; amount lines "At
  most …" / "Try to stay under …" / "At least …"); `RuleEditorScreen.kt:357-365` ("A goal…", "A limit…", "A softer
  cap…"); `:117-120` titles "Edit" / "New goal or limit"; `:156-157` "Delete this rule?" vs "Delete this goal?";
  `:142-147` "This rule no longer exists"; `:233-235` "Paused rules are kept but not evaluated" next to a switch
  labelled "On"; `GoalsScreen.kt:305-309` empty state "a minimum … or a limit"; `:559-563` "limits respected" /
  "goals reached" / Personal "kept under" / "done"; `CategoryDetailScreen.kt:335-339` "Delete rules" / "Disable rules";
  tab label "Goals"; `AppDetailScreen.kt:260` "Goals & limits today".
- **Why it matters:** "Limit" (at most, alerts, amber/red) and "Stay under" (at most, no alerts, neutral) are the
  same number with different side effects, and the label doesn't say which one notifies. "Rule" leaks from the
  data model into user copy. "On" vs "Paused" are two words for one state. Users will not predict which type to
  pick, and the summary line counts them differently.
- **Options:**
  A) Two user-facing types: **"At least"** (goal) and **"At most"** (limit), with a separate switch **"Alert me
     when I get close"** (on by default for screen time, off for personal) replacing the Limit/Stay-under split.
     Keeps the model (`LIMIT` = at most + alert, `MAX_GOAL` = at most without) but presents one concept + one
     toggle.
  B) Keep three types; rename to "Limit (alerts)", "Stay under (no alerts)", "At least". Copy-only.
  C) Glossary in copy: never "rule"/"cap" in UI; "goal" = any item on the Goals tab; "limit" only for at-most items
     that alert; status word "Paused" and switch label "Paused"/"Active" consistently.
- **Recommendation:** A + C. Add a copy checklist to DESIGN.md ("goal", "at least", "at most", "paused", "done",
  never "rule"/"cap"/"evaluated").
- **Decision needed from the owner:** yes — merge Limit and Stay under into "At most" + an alert switch?
- **Status:** A + C done 2026-12-01 (D-5): the UI says "At least" and "At most"; an alerting "At most" goal has "Alert
  me when I get close" on; "limit" only names alerting goals; "rule" and "cap" are gone from user-visible copy;
  "Paused". The model keeps its three types. See DESIGN.md "Words we use".

### UX-12: Stale copy points to a "Categories tab" that no longer exists
- **Status:** option A done 2026-12-01 (text now says "Create one under Screen time → Categories"); option B
  (inline creation) remains a choice.
- **Severity / value:** medium · **Effort:** S
- **Evidence:** `RuleEditorScreen.kt:323` "No categories yet. Create them in the Categories tab." — since FIT-10
  Categories is a view inside the Screen time tab (`TopLevelDestination.kt:22-41`).
- **Why it matters:** dead-end instruction in the middle of creating a limit; the user must leave the editor and
  hunt. Also no way to create a category inline here, while App detail *can* create one (`CategoryPickerSheet` →
  "New category").
- **Options:** A) Fix the text ("Create one under Screen time → Categories"). B) Reuse `CategoryPickerSheet` /
  `CategoryEditDialog` so a category can be created inline.
- **Recommendation:** B (the component already exists in `core:ui`).
- **Decision needed from the owner:** no.

### UX-13: Delete and Archive are offered twice and Save sits only at the bottom
- **Severity / value:** low · **Effort:** S
- **Evidence:** `RuleEditorScreen.kt:127-133` (Delete icon in app bar), `:154-175` (delete dialog with *Archive* in
  the dismiss slot next to Cancel), `:246-251` (Archive outlined button under Save); Save only at `:245`.
- **Why it matters:** "Archive" as a dismiss-side button of a Delete dialog is unusual (three buttons, two of them
  non-destructive); the same action twice in one screen adds noise. Closing with ✕ discards edits silently (no
  "Discard changes?").
- **Options:** A) App bar: ✕ · title · **Save**; overflow ⋮ with Archive and Delete. Delete dialog: Cancel /
  Delete, body mentions "Archive instead keeps the entries" with Archive as a text link. B) Keep, but drop the
  bottom Archive button.
- **Recommendation:** A + a discard-changes confirmation when the form is dirty.
- **Decision needed from the owner:** no.
- **Status:** A done 2026-12-01: app bar ✕ · title · **Save** · ⋮ (Archive for personal goals, Delete); the bottom
  Save and Archive buttons are gone; the Delete dialog is Cancel / Delete and its text points to Archive; ✕ or back
  with unsaved edits asks "Discard changes?" (`RuleEditorUiState.Editing.isDirty`, tested in
  `RuleEditorViewModelTest`). The Archive "text link" inside the dialog was not added: Archive is one tap away in ⋮.
  Pending on a device: a visual check of the app bar on a narrow screen.

### UX-14: Goals tab shows every goal twice (tiles grid, then the same items as rows) plus a summary card
- **Severity / value:** high · **Effort:** S–M
- **Evidence:** `GoalsScreen.kt:357-371` (Summary card → `GoalTiles` → sections Limits/Goals/Today/One-off/Not
  active today/Paused/Completed with `RuleProgressRow`s of the same rules); `GoalTiles.kt:37-71` (hero ring + 2 tiles
  + 2-column grid + `HorizontalPager` pages of 6 with dots); `docs/features/goals-tiles-design.md` D4 ("Keep the list
  under the tiles: yes (recommended)").
- **Why it matters:** with 5 goals the user scrolls through a summary, a ring, 4 tiles and then 5 rows that repeat
  the same numbers in a second visual language (fill tiles vs. bar rows). Paging tiles horizontally inside a
  vertical list hides goals 9+ behind a swipe that TalkBack users can't discover (dots are
  `clearAndSetSemantics {}`, `GoalTiles.kt:100-105`). The Summary text ("2 of 3 limits respected") is also on
  Today (`TodayScreen.kt:228-246`).
- **Options:**
  A) Tiles only, no pager (wrap all tiles in the grid); inactive/paused/completed go to one collapsed "Not today &
     paused (n)" row. Editing = tap tile (already), reorder = long-press drag in the grid.
  B) List only (rows), with the hero ring kept at the top for the first goal. Denser, better for >10 goals and
     large fonts.
  C) User toggle Grid/List in the app bar. Most flexible, one more control.
- **Recommendation:** A for phones (it is the design the owner chose for glanceability), drop the summary card
  (the ring + tile colours already say it) and the pager. Revisit D4 in goals-tiles-design.md.
- **Decision needed from the owner:** yes — tiles *or* list, not both?
- **Status:** A done 2026-12-01 (D-5 Direction B): the Goals tab is one list for every area (no domain tabs): the ring
  and tiles of every running goal in one grid (no pages), then "Not today & paused (n)" and "Completed (n)" collapsed.
  The summary card and the duplicate rows are gone. Unmeasured goals show "No data yet".

### UX-15: Tapping a goal does different things per domain
- **Severity / value:** medium · **Effort:** S
- **Evidence:** `GoalsScreen.kt:326-336` (custom → log sheet; screen time/fitness → editor), `LogSheet.kt` (has an
  Edit button), Today/App detail rows open the editor (`AppNavHost.kt:69-73`).
- **Why it matters:** the same tile looks identical across tabs but opens a bottom sheet in Personal and a
  full-screen editor elsewhere. A user exploring a screen-time limit (to see history) lands in an edit form and can
  change it accidentally; there is no read-only goal detail with history for measured goals.
- **Options:** A) Tap always opens a **goal detail sheet** (progress, last 7 periods/streak, Log for personal,
  Edit button); editing is one tap further everywhere. B) Keep as is but label: the tile's ⋮/long-press offers
  "Edit". 
- **Recommendation:** A — it unifies behaviour and gives screen-time/fitness goals a history view (ADR-0013
  snapshots make it possible later).
- **Decision needed from the owner:** yes — one "goal detail" sheet for all domains?

### UX-16: Log sheet: up to 50 entries in a non-scrolling column; entry delete has no undo
- **Status:** option A done 2026-12-01: the sheet is a `LazyColumn`; deleting shows a "Deleted +n · Undo" row inside
  the sheet (a snackbar would sit behind the modal sheet), which puts the entry back with its day and time. JVM test
  added; look and feel on the device with CUS-13.
- **Severity / value:** medium · **Effort:** S
- **Evidence:** `feature/goals/.../LogSheet.kt:67-122` (`ModalBottomSheet { Column { … Entries(…) } }`, no
  `verticalScroll`/`LazyColumn`), `:149-161` (`entries.take(50)`, ✕ deletes immediately), `:112-120` ("Set today's
  amount…", "Log for yesterday").
- **Why it matters:** a weekly/monthly "8 glasses a day" goal reaches dozens of entries; rows past the sheet's max
  height are unreachable (and at 200 % font much sooner). A mis-tap on ✕ deletes data with no way back, while quick
  log *does* offer Undo (`GoalsScreen.kt:106-115`) — inconsistent safety.
- **Options:** A) Make the sheet content a `LazyColumn` (header + controls as items), and show a snackbar "Entry
  deleted · Undo" for deletes. B) Show only today's entries + "Show all (n)" link to a full-screen history.
- **Recommendation:** A now; B when a goal-detail screen exists (UX-15).
- **Decision needed from the owner:** no.

### UX-17: Five ways to log a personal goal
- **Severity / value:** low · **Effort:** S
- **Evidence:** quick ✓/+ on the tile (`RuleTiles.kt:159-161`), on the hero ring (`:273`), on the row
  (`GoalsScreen.kt:546-550`), −/+ in the log sheet (`LogSheet.kt:89-111`), "Set today's amount…" and "Log for
  yesterday" (`:112-120`), plus the reminder notification's "Done"/"+1" action (PROJECT_GUIDE decision 21).
- **Why it matters:** each is reasonable alone, but on one screen the same goal has a ✓ in its tile *and* in its
  row, two adjacent targets doing the same thing. Once UX-14 removes the duplicate list this resolves itself.
- **Options:** A) Quick button on tiles only (and notification); sheet keeps −/+, set and yesterday. B) Keep.
- **Recommendation:** A (falls out of UX-14).
- **Decision needed from the owner:** no.
- **Status:** done 2026-12-01 with UX-14 A: the row list and its ✓ / + button are gone, so a personal goal is logged
  from its tile's ✓ / +, from its log sheet (tap the tile) or from its reminder notification.

### UX-18: Fitness goals live in two places; Fitness tab has two chip rows stacked
- **Severity / value:** medium · **Effort:** S–M
- **Evidence:** `feature/fitness/.../FitnessScreen.kt:205-235` ("Goals today" rows + "Add goal", tap → editor) vs.
  Goals tab → Fitness domain (`GoalsScreen.kt:257-278`, tiles + rows + banners `:492-518`); header
  `FitnessScreen.kt:164-186` = banners → 7 range chips → navigator → view chips (`FitnessView` Steps · Walking &
  hiking · Cycling …, scrolling) → total card. "Goals today" header also lists weekly/monthly goals.
- **Why it matters:** two places to see and add the same fitness goals, with different visuals (rows here,
  tiles there) and different banners for the same Health Connect problems (Fitness `statusBanners` vs Goals
  `fitnessBanners`). Two horizontally scrolling chip rows on top of each other are hard to parse and both hide
  options off-screen.
- **Options:** A) Keep fitness goals only on Goals; Fitness shows a one-line "2 of 3 fitness goals on track ›"
  link. B) Keep them only on Fitness and drop the Goals→Fitness domain tab (Goals then = screen time + personal).
  C) Merge Fitness into Today as a "Steps & activities" card (Direction A) and keep goals on Goals.
- **Recommendation:** A (or C if Direction A is chosen). Replace the view chips with a `SingleChoiceSegmentedButton`
  of 3 options (Steps / Walks & hikes / Rides) or a dropdown in the total card. Rename "Goals today" → "Goals".
- **Decision needed from the owner:** yes — where do fitness goals live: Goals tab or Fitness tab?

### UX-19: Settings: the Health Connect block is 9 rows, notifications have no home, a toggle is split in two
- **Severity / value:** medium · **Effort:** S–M
- **Evidence:** `feature/settings/.../SettingsScreen.kt:109-219` (Tracking: Usage access, Hidden apps, Weeks +
  segmented; Health Connect; Appearance: Theme segmented + Dynamic color; Privacy paragraph; About/Version);
  `HealthConnectSettings.kt:49-111` (Show fitness, Health Connect status, Data read, Past data, Background,
  History/Re-import, Last update/Update now, Goal reached notifications, Disconnect). No section for limit alerts,
  personal reminders or quiet hours; the only notification toggle is "Goal reached notifications" inside Health
  Connect. `SettingsScreen.kt:241-249` section headers lack `heading()` semantics.
- **Why it matters:** fitness plumbing dominates Settings (~60 % of rows when connected) although most of it is
  diagnostic. Users looking for "stop the limit notifications" find nothing and must go to Android settings.
  "Weeks" (ISO vs locale) is an expert setting given equal weight to Theme.
- **Options:** A) Top-level Settings = 5 rows: *Usage access* (status) · *Notifications ›* · *Fitness & Health
  Connect ›* (subpage with the 9 rows) · *Appearance ›* · *Privacy & about ›*. Hidden apps and Weeks go under a
  "Tracking ›" or "Advanced" subpage. B) Keep one page but collapse Health Connect to Status + "Manage ›".
- **Recommendation:** A. Add a Notifications subpage: Limit alerts (on/off, at 80 %/100 %), Personal reminders,
  Fitness celebrations, each linking to its Android channel (`Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS`).
- **Decision needed from the owner:** no (layout), yes if new notification preferences are added — which ones?
- **Status:** A done 2026-12-06 without new preferences: Settings is Usage access · Tracking › · Notifications › ·
  Fitness & Health Connect › · Appearance › · Data & backup › · Diagnostics › · Privacy & about ›, each row with its
  state (`SettingsScreen.kt`, `SettingsPages.kt`, route `SettingsPageRoute`). Notifications shows whether the app may
  notify and one row per channel (Off when blocked) that opens Android's page for it; "Goal reached notifications"
  moved there from Health Connect. Channel ids are shared in `core:common` `NotificationChannelIds`. JVM test
  `SettingsSummariesTest`; on-device check pending.

### UX-20: Switch rows don't announce on/off to TalkBack, or have two focus targets
- **Severity / value:** medium (accessibility) · **Effort:** S
- **Evidence:** `HealthConnectSettings.kt:50-55` and `:98-103` (`Switch(onCheckedChange = null)` inside a
  `ListItem` with plain `clickable` — no toggleable semantics anywhere, so TalkBack says "double tap to activate"
  without "on/off"); `SettingsScreen.kt:188-200` and `AppDetailScreen.kt:233-243` (switch with its own handler
  *and* clickable row → two stops); `RuleEditorScreen.kt:238-243`, `CustomGoalSection.kt:163-171` use
  `selectable(role = Role.Switch)` (announces "selected", not "on").
- **Why it matters:** core settings (Show fitness, celebrations, Hide app) are ambiguous for screen-reader users.
- **Options:** A) One shared `SwitchListItem` in `core:designsystem` using `Modifier.toggleable(value, role =
  Role.Switch)` with `Switch(onCheckedChange = null)`. B) Fix each call site.
- **Recommendation:** A (also fixes UX-06's double target).
- **Decision needed from the owner:** no.
- **Status:** option A done 2026-12-01: `SwitchListItem` in `core:designsystem` (one `toggleable` row, Switch role)
  replaces all six switch rows (Show fitness, Goal reached notifications, Dynamic color, Hide from screen time,
  rule On, Remind me). TalkBack check on a device pending (TRK-09 freeze).

### UX-21: Declining Health Connect at onboarding still leaves a Fitness bottom tab and a Fitness goals tab
- **Severity / value:** high (simplicity for non-fitness users) · **Effort:** S
- **Evidence:** `feature/onboarding/.../OnboardingViewModel.kt:83-91` ("Not now" only sends Done; `fitnessEnabled`
  stays at its default `true`, `core/model/.../UserPreferences.kt:14`); `TopLevelDestination.kt:60-63` shows
  Fitness while enabled; `GoalsViewModel.kt:83-86` shows the Fitness domain tab while enabled;
  `OnboardingScreen.kt:111-115` "You can connect later from the Fitness tab or Settings".
- **Why it matters:** the user said "Not now" to fitness and still gets a Fitness tab that opens on a "Connect"
  screen and a Goals sub-tab with an empty fitness state — two permanent places nudging a feature they declined.
  For a phone without Health Connect data (or users who don't care), the app is one tab and one sub-tab bigger
  than needed.
- **Options:** A) "Not now" sets `fitnessEnabled = false` (Fitness tab and domain tab disappear); re-enable from
  Settings → "Show fitness" or from a one-time card on Today ("Track steps too? Connect"). B) Keep Fitness but hide
  it until connected. C) Keep as is.
- **Recommendation:** A, and change the hint to "You can turn it on later in Settings".
- **Decision needed from the owner:** yes — should "Not now" turn fitness off?

### UX-22: Notification permission is asked late, in one place, and the second "Allow" can silently do nothing
- **Status:** the "silently does nothing" part is fixed 2026-12-01: "asked" is stored in DataStore and combined
  with `shouldShowRequestPermissionRationale`, so after a permanent denial (or notifications blocked in Settings)
  "Allow" opens the app's notification settings. JVM test for the stored flag; prompt flow to check on the device.
  Still open: asking in context after saving the first limit or reminder (option A).
- **Severity / value:** medium · **Effort:** S
- **Evidence:** `feature/goals/.../NotificationPermission.kt:28-52` (`asked` is `rememberSaveable` — lost when the
  app restarts, so after a permanent denial the next "Allow" launches a request Android ignores; no
  `shouldShowRequestPermissionRationale` check); the only prompt is the Goals banner (`GoalsScreen.kt:344-356`),
  shown only on the Goals tab; saving a limit or a personal goal with a reminder in the editor doesn't ask.
- **Why it matters:** the user creates a limit expecting an alert at 80 %, never visits the Goals list again (it's
  reachable from App detail), and gets no notification. When the user taps "Allow" after a restart and nothing
  happens, it looks broken.
- **Options:** A) Ask in context: after Save of the first limit / reminder-enabled goal, show the system prompt with
  a one-line rationale; if denied permanently (no rationale and not granted after asking once — persist "asked" in
  DataStore), open the app's notification settings. B) Add notifications as an optional onboarding step. Users
  dislike permission walls before value; not recommended.
- **Recommendation:** A, plus show the "Notifications are off" state on Today's goals summary card too.
- **Decision needed from the owner:** no.

### UX-23: Notifications: four channels, all default importance, no grouping, taps land on a list not the goal
- **Severity / value:** medium · **Effort:** S–M
- **Evidence:** `core/work/.../RuleNotifier.kt:33-49` (Limits, Goal reminders, Fitness reminders, Personal reminders,
  all `IMPORTANCE_DEFAULT`), `:87-105` (no `setGroup`, content intent opens the Goals *tab* of the domain
  `:122-132`); texts in `core/domain/.../RuleNotificationPlanner.kt:110-119, 162-180, 247-257` ("Limit reached:
  Chat", "Time for German", motivational lines) and `FitnessNotificationTexts.kt`, `CustomNotificationTexts.kt`.
  Screen-time and fitness goal reminders have no per-goal on/off, while personal goals do (`CustomGoalSection.kt:149-199`).
- **Why it matters:** several goals → several separate notifications in the shade with sound. The 80 % warning
  and the 100 % "Limit reached" have the same importance. A tap opens the whole Goals tab, not the goal, so the
  user must find it. Inconsistent reminder control across domains is another thing to learn.
- **Options:** A) Group per channel (`setGroup` + summary), 80 % warnings at `IMPORTANCE_LOW` (silent, separate
  channel "Limit warnings"), 100 % at default. Deep link to the goal (detail sheet from UX-15). B) Add one "Remind
  me" switch to *every* goal editor (default on for at-least goals, as today) so all domains behave alike. C) Add a
  "Snooze for today" action on limit notifications (calm, user in control).
- **Recommendation:** A + B; C if users ask. Keep motivational copy calm (DESIGN principle 2): avoid "Go!".
- **Decision needed from the owner:** yes — per-goal reminder switch for screen-time and fitness goals too?

### UX-24: No string resources: ~530 hard-coded UI strings, including notification texts in the domain layer
- **Status:** clock part done 2026-12-01: the reminder picker and reminder times follow the phone's 12/24-hour
  setting. Moving strings to resources waits for the localization decision (D-8).
- **Severity / value:** medium (high if localization is planned) · **Effort:** L
- **Evidence:** `app/src/main/res/values/strings.xml` has 5 strings (app name, tab labels); zero `stringResource(`
  calls in `feature/` and `core/` (searched); ~530 lines with UI literals (`Text("…")`, `contentDescription = "…"`,
  `title = "…"`); plurals done by hand (`if (count == 1) "1 app" else "$count apps"`, e.g. `TodayScreen.kt:221`,
  `CategoriesScreen.kt:206`); notification copy built in `core:domain` (`RuleNotificationPlanner.kt`); fixed formats
  `"%02d:%02d"` (`CustomGoalSection.kt:226-227`), `is24Hour = true` for the reminder picker (`:207`), "Week 48".
- **Why it matters:** no translation is possible, hand-made plurals are wrong in most languages, and the 24-hour
  clock is forced on 12-hour locales (US/UK users). Moving strings later touches every file; it gets more expensive
  with every feature. Notification text in `core:domain` can't use Android resources without passing a context or
  an abstraction.
- **Options:** A) Move to `strings.xml`/`plurals` per module now, feature by feature, plus a lint rule
  (`HardcodedText` doesn't cover Compose — add a detekt rule or review checklist). B) Defer until a second language
  is decided; at least fix plurals and the 24-hour clock (`DateFormat.is24HourFormat(context)`).
- **Recommendation:** B now (S), A before any Play listing in another language. Decide with the monetization review
  (05) whether non-English markets matter.
- **Decision needed from the owner:** yes — is localization on the roadmap (which languages, when)?

### UX-25: Fixed-size ring, tiles and chart bands won't survive 200 % font scale
- **Severity / value:** medium (accessibility) · **Effort:** M
- **Evidence:** `core/ui/.../RuleTiles.kt:420-421` (`RING_SIZE = 132.dp`, the number in `headlineMedium` 28 sp →
  56 sp at 200 %: "10h 05m" no longer fits inside a 108 dp inner circle), `:151-158` tile names `maxLines = 1`
  (long goal names like "German learning" truncate in a half-width tile), `:166-182` big number `maxLines = 1`
  with no `softWrap`/auto-size; `BarChart.kt:72` (`LabelArea = 18.dp`); 7 + 4 chips in two horizontal-scrolling
  rows (Fitness). BACKLOG A11Y-01 ("200 % font size … ◐") is still open.
- **Why it matters:** Android 14+ non-linear font scaling up to 200 % is common among older users — exactly the
  "calm" audience. Clipped numbers defeat the "one glance" principle.
- **Options:** A) Size the ring from the measured text (or switch to a 1-column tile list above `fontScale ≥ 1.5`).
  B) Use `TextAutoSize` (Compose 1.8+ `BasicText(autoSize = …)`) for the big numbers and allow 2 lines for tile
  names. C) Grid → single column at large font / narrow width (`LocalDensity.fontScale`).
- **Recommendation:** B + C; add `@PreviewFontScale` / `@PreviewScreenSizes` previews for tiles, Today and editor
  (JVM screenshot tests, e.g. Roborazzi/Paparazzi, avoid the instrumentation freeze).
- **Decision needed from the owner:** no.
- **Status:** B + C done 2026-12-06: tile and ring numbers use `BasicText(autoSize = StepBased)` (down to half size,
  one line), names get two lines, the ring's text is inset inside the stroke; from 150 % font size the Goals grid is
  one column with the ring on its own row (`tileColumns`, JVM-tested). The chart label bands are measured (UX-05).
  Screenshot tests and the 200 % device pass (A11Y-01) remain.

### UX-26: Fallback colour scheme defines only two colours; dark mode relies on M3 baseline purple
- **Severity / value:** low · **Effort:** S
- **Evidence:** `core/designsystem/.../Theme.kt:13-14` (`lightColorScheme(primary = Teal40, secondary = Amber40)`,
  everything else baseline — tertiary, surfaces, containers are the default purple-tinted M3 palette);
  `Color.kt:5-6` ("Generate a full scheme with Material Theme Builder when refining"); dynamic colour on by default
  (`UserPreferences.kt:6`), so most users never see it — until they switch dynamic colour off.
- **Why it matters:** with dynamic colour off, `primaryContainer`, `tertiary` (used for Steps tiles,
  `RuleTiles.kt:350`) and surfaces clash with teal/amber; dark scheme has teal-80 primary on purple-tinted surfaces.
- **Options:** A) Generate the full light/dark scheme with Material Theme Builder from the teal seed (`#00696B`),
  including the custom `warning`/`success` roles of UX-04. B) Drop the "Dynamic color" switch and always use
  dynamic colour (minSdk 31 supports it) — one setting fewer.
- **Recommendation:** A (S) — and consider B as part of settings simplification.
- **Decision needed from the owner:** yes (B) — keep the Dynamic colour switch?

### UX-27: Motion: essentially none; list changes jump
- **Severity / value:** low · **Effort:** S
- **Evidence:** one animation API use in the whole app (`GoalsReorder.kt`); no `Modifier.animateItem()` in lazy
  lists, no `AnimatedContent` for range changes, no progress animation on tiles/ring (searched `src/main`).
- **Why it matters:** a quick-log tap moves a goal between sections or completes a tile; without animation the
  change is easy to miss (the snackbar is the only feedback). Tile fill animating to its new value is the cheapest
  "reward" for logging.
- **Options:** A) `animateItem()` on all keyed lazy items + `animateFloatAsState` for tile/ring fraction (respect
  "Remove animations" via the default motion scheme). B) Leave.
- **Recommendation:** A (S, high perceived quality).
- **Decision needed from the owner:** no.
- **Status:** done 2026-12-01 (A). The tile fill, hero ring sweep and rule-row bars animate with
  `animateFloatAsState`; the default spring follows the system animation scale. Keyed rows on Today, Goals, App
  detail, Categories, Category detail, Fitness and Hidden apps use `Modifier.animateItem()`. Pending: a look on a device.

### UX-28: Large screens and landscape: rail only; content is a stretched phone column
- **Severity / value:** low (now) · **Effort:** M
- **Evidence:** `app/.../ui/TaskmoniumApp.kt:50-54` (`NavigationSuiteScaffold` switches bar → rail); no
  `ListDetailPaneScaffold`, no max content width; Today/Goals are single `LazyColumn`s; tiles are a fixed 2-column
  grid (`GoalTiles.kt:122`).
- **Why it matters:** on a tablet/foldable or a phone in landscape, rows stretch to 800+ dp, the chart becomes
  very wide and flat, App detail replaces the list instead of sitting beside it. Not a priority for a Pixel-first
  app, but Play's large-screen quality tiers affect visibility.
- **Options:** A) Cap content width at ~600 dp and centre it (S). B) List-detail for Today → App detail and Goals →
  goal detail on expanded widths (M). C) Adaptive tile columns (2 → 3/4 by width).
- **Recommendation:** A + C now; B only if tablets matter commercially.
- **Decision needed from the owner:** no.

### UX-29: No widget or Quick Settings tile — the strongest daily-loop shortcut is missing
- **Severity / value:** high (value) · **Effort:** M
- **Evidence:** no `<receiver>`/app-widget/tile service in `app/src/main/AndroidManifest.xml`; BACKLOG CUS-14
  (P3, "widget or Quick Settings tile for one-tap logging"), WID ("today's total + top 3 apps", later), WEAR
  (tile).
- **Why it matters:** the daily loop (see UX-30) is "glance at today's total / tick off a habit". Competing
  digital-wellbeing and habit apps live on the home screen; a widget answers DESIGN principle 1 with zero taps
  and drives retention more than any in-app polish. Glance reuses the existing use cases.
- **Options:** A) One Glance widget "Today": total screen time + ring of the first goal + up to 3 personal goals
  with ✓/+ buttons (resizable: small = total only). B) Quick Settings tile "Screen time today: 2h 15m" (tap opens
  Today) — S effort, high visibility. C) Both, A first.
- **Recommendation:** B quickly (S), then A; raise CUS-14/WID priority to P2. Also a candidate for a one-time
  "supporter" unlock if the monetization review (05) chooses that model.
- **Decision needed from the owner:** yes — priority of widget / QS tile vs. further in-app features?

### UX-30: The core daily loop costs 3–4 taps for the most frequent action (ticking off a habit)
- **Severity / value:** high · **Effort:** M (depends on direction)
- **Evidence (tap counts from the code, app already open on Today):**

  | Task | Path | Taps |
  |---|---|---|
  | How much today? | Today total card (below 4 header rows, UX-02) | 0 (but scroll-free only on tall phones) |
  | Am I within my limits? | Today `RulesSummary` text (`TodayScreen.kt:228-246`) → Goals tab → maybe domain tab | 1–2 |
  | Tick off "Vitamin D" | Goals tab → Personal tab (if another domain was last) → ✓ | 2–3 (+ launching the app) |
  | Log "+1 glass" for yesterday | Goals → Personal → tile → "Log for yesterday" | 3–4 |
  | Limit Instagram to 30 min | Today → Instagram row → scroll past range/chart/category/hide → "Add a goal or limit" → (type already Limit, `RuleEditorViewModel.kt:44`) → 30m chip → scroll → Save | 5–6 |
  | Steps today | Fitness tab (or Goals → Fitness) | 1–2 |
- **Why it matters:** usage tracking is passive; the *active* loop is goals and habits. Today shows goals only as a
  sentence ("2 of 3 limits respected") with no tap target (`RulesSummary` card isn't clickable) — the most natural
  shortcut is missing. Personal goals (manual logging, highest frequency) are the deepest.
- **Options:** A) Make Today the daily home: total + a horizontal strip/grid of *all* goal tiles (all domains) with
  quick log; tap the strip header → Goals. Goals becomes the management screen. B) Make the `RulesSummary` card
  clickable (→ Goals on the most urgent domain) and remember Personal as the default domain once it has goals
  (cheap). C) Widget/QS tile (UX-29) for zero-tap glance and one-tap log.
- **Recommendation:** B now (S), A as part of Direction A or B, C in parallel.
- **Decision needed from the owner:** yes — should goals (with quick log) appear on Today?

### UX-31: Feedback is inconsistent: some destructive actions have Undo, others none; Save gives no confirmation
- **Severity / value:** medium · **Effort:** S
- **Evidence:** Undo exists for quick log (`GoalsScreen.kt:106-115`) and category app removal
  (`CategoryDetailScreen.kt:84`); none for Hide app (`AppDetailScreen.kt:233-243`), delete log entry
  (`LogSheet.kt:156`), Restore/Archive/Do again (`GoalsScreen.kt:427, 457`), delete rule (dialog only); editor Save
  closes without a snackbar (`RuleEditorScreen.kt:96`), so after creating a limit from App detail the user returns
  to a long screen and must find the new row.
- **Why it matters:** predictable safety builds trust; "calm" includes "nothing I tap is irreversible".
- **Options:** A) Rule: every one-tap destructive or state-changing action shows a snackbar with Undo; dialogs only
  for bulk/irreversible deletes. Save shows "Limit saved" on the previous screen. B) Leave.
- **Recommendation:** A; add to DESIGN.md as a principle.
- **Decision needed from the owner:** no.
- **Status:** done 2026-12-01 (A). Restore and Do again show Undo (re-archive at the old time / remove the copy);
  hide app (UX-06), log entry delete (UX-16), quick log and category removal already had it. The editor closes with
  "Limit saved" / "Goal saved" / "Goal archived" / "… deleted", shown via the previous back stack entry's
  `SavedStateHandle` (`EditorMessageEffect`, core:ui) on Goals, Fitness, App detail and Category detail. Rule delete
  keeps its confirm dialog (irreversible). DESIGN.md principle 5.

### UX-32: Empty states are good individually but don't teach the app as a whole
- **Severity / value:** low · **Effort:** S
- **Evidence:** three different Goals empty states per domain (`GoalsScreen.kt:280-314`) each with its own CTA;
  Fitness has its own "No fitness goals yet" text (`FitnessScreen.kt:215-224`); Today "No data for this period"
  (`TodayScreen.kt:296-311`); the FAB "Add" is *hidden* when a domain is empty (`GoalsScreen.kt:180-187`), so the
  primary action moves from FAB to the empty-state button and back.
- **Why it matters:** a new user who opens Goals sees "No goals or limits yet" on Screen time but doesn't learn
  that Personal and Fitness exist unless they read the tabs. Moving the primary action is a small M3 inconsistency.
- **Options:** A) One Goals empty state with 4–6 template chips across domains ("Limit social media to 1h",
  "8,000 steps a day", "Take vitamins daily", "Read 20 pages"), each opening a prefilled editor; keep the FAB always
  visible. B) Keep per-domain states, keep FAB visible.
- **Recommendation:** A (pairs with UX-10's template sheet).
- **Decision needed from the owner:** no.
- **Status:** done 2026-12-01 (A, keeping each tab's short explanation). The "Add" FAB is always shown on Goals
  (except while reordering or in Archived). An empty tab shows its text plus "Or start from an example": six
  `GoalTemplate`s across the areas shown, this tab's first (screen time under 3 h, 8,000 steps, 3 rides a week, take
  vitamins, 8 glasses of water, read 20 pages). Each opens the editor prefilled (`RuleEditorRoute.template`); nothing
  is saved until Save. The Fitness screen's own empty text is unchanged. Pending: a look on the device.

### UX-33: Material 3 conformance — mostly good; a few deviations
- **Severity / value:** low · **Effort:** S
- **Evidence / notes:**
  - Good: `NavigationSuiteScaffold`, `TopAppBar`, `ListItem`, `FilterChip`, `SegmentedButton` (Settings),
    `ModalBottomSheet`, `PullToRefreshBox`, `EmptyState`, edge-to-edge (`MainActivity.kt:38`), splash API.
  - Filter chips used as single-select radio groups (period kind, rule type, period, "Track it as") — M3 recommends
    `SegmentedButton` for 2–5 mutually exclusive options; chips for filters. (`RuleEditorScreen.kt:345-356`,
    `RulePeriodSection.kt:59-90`, `CustomGoalSection.kt:81-89`.)
  - Top app bars never collapse (`TopAppBar` without `scrollBehavior`), so on Today ~25 % of the screen is fixed
    header. A `LargeTopAppBar`/`enterAlways` behaviour would give space back.
  - Editor uses a full-screen form with ✕ but Save at the bottom; M3 full-screen dialog pattern puts "Save" in the
    app bar (UX-13).
  - Text-styled "Change" in a `ListItem` trailing slot (`AppDetailScreen.kt:230`) looks like a button but isn't one.
- **Recommendation:** Segmented buttons for ≤4 exclusive options, `enterAlwaysScrollBehavior` on tab screens, Save
  in app bar.
- **Decision needed from the owner:** no.
- **Status:** done 2026-12-01. Editor choices with 2–3 short options are a `SingleChoiceSegmentedButtonRow`
  (`ChoiceRow`): For (app / category / all), Type, Track it as, a personal goal's Type, and an activity's Count. The
  fitness "What" (4 longer labels), the period/schedule (up to 5 with "Custom") and the period-kind selector stay
  chips. Today, Categories, Fitness, Goals and Settings use `enterAlwaysScrollBehavior`. Save in the app bar was done in
  UX-13, the "Change" text in UX-06. Pending: a look on the device at the 3-segment rows (label wrap).

## Per screen: keep · cut · merge · change

| Screen | Keep | Cut | Merge | Change |
|---|---|---|---|---|
| **Onboarding** (usage access) | One page, 3 points, re-check on resume, privacy statement, auto-continue | — | — | Shorten the privacy point to one sentence + "More" (backup wording lives in Settings) |
| **Onboarding** (Health Connect) | Optional page, only when HC is available | — | — | "Not now" turns fitness off (UX-21) |
| **Today / Screen time** | Total + chart + app list, freshness banner, near/over-limit badge, pull-to-refresh | App-bar Refresh icon (UX-03); rolling 24h/48h/7d chips (to picker, UX-02) | Categories as a card/section (UX-08) | Goals strip with quick log or clickable summary (UX-30); collapsing app bar |
| **App detail** | Range chart, sessions/by-day rows, "Goals & limits today" | — | Category + Hide into ⋮ (UX-06) | Undo for Hide; one toggleable row |
| **Categories / Category detail** | Category totals, colour, add/remove apps with Undo, delete dialog that names rules | Duplicate header | Into Today (card) or same-screen toggle sharing the period | Named colours (UX-09) |
| **Goals** | Tiles + hero ring, reorder, archive, snackbar undo, banners | Summary card; duplicate row list (UX-14); tile pager | Domain tabs → one list grouped or filtered (Direction B) | FAB always visible; one tap behaviour (goal detail sheet, UX-15) |
| **Rule editor** | Validation messages, presets, live amount text, delete dialog naming entries | Bottom Archive button duplicate | Limit + Stay under → "At most" + alert switch (UX-11) | "More options" fold, Save in app bar, template entry (UX-10), inline category create (UX-12) |
| **Log sheet** | −/+, set amount, log for yesterday, Edit link | — | — | Scrollable, Undo on entry delete (UX-16) |
| **Fitness** | Steps/activities chart, activity list → detail, sync line, HC status banners | "Goals today" list (UX-18) | Possibly into Today (Direction A) | Segmented view selector instead of 2nd chip row |
| **Activity detail** | "Recorded by", "Open in <app>" | — | — | — (not reviewed in depth) |
| **Settings** | Usage access status, hidden apps, theme, privacy, version | Dynamic-colour switch (optional, UX-26) | HC 9 rows → "Fitness & Health Connect ›" subpage | New "Notifications ›" subpage (UX-19); "Weeks" into an Advanced subpage |
| **Hidden apps** | Clear empty state, unhide | — | — | — |
| **Notifications** | Channels per area, "Done/+1" action, "Logged." confirmation | — | — | Grouping, silent 80 % warnings, deep link to the goal, per-goal reminder switch (UX-23) |

## Simplification directions (options for the owner)

The directions are not exclusive: B and C can be combined with A. Findings that apply to all of them (UX-04,
UX-11, UX-12, UX-16, UX-20, UX-22, UX-24 plurals/clock, UX-31) should be done whatever is chosen.

### Direction A — "Today · Goals · More" (three tabs)

```
┌──────────────────────────────┐   ┌──────────────────────────────┐
│ Today                    ⚙︎   │   │ Goals                    ⇅ ⋮ │
│ ◀  Today, 1 Dec  ▾  ▶  [Day▾]│   │ [All] [Screen] [Fit] [Mine]  │ ← filter chips, not tabs
│  3h 12m      ▁▃▅█▂▁          │   │ ╭────╮ ┌──────┐┌──────┐      │
│  avg 2h 50m · +8 %           │   │ │ 72%│ │Social│ │Steps │      │
│ ── Goals ─────────────── › ──│   │ ╰────╯ └──────┘└──────┘      │
│ [Social 52/60m][Vit D ✓][+💧]│   │ ┌──────┐┌──────┐┌──────┐     │
│ ── Steps 6,240 · 1 walk ── › │   │ │Read  │ │Water │ │Ride  │    │
│ ── Apps ─── Categories ──────│   │ └──────┘└──────┘└──────┘     │
│ ◉ Chat          1h 15m       │   │ Not today & paused (3)  ▾    │
│ ◉ Video           48m        │   │                     [+ Add]  │
└──────────────────────────────┘   └──────────────────────────────┘
   Today        Goals       More        (More = Settings, Hidden apps, Fitness history, About)
```

- **What it removes:** the Fitness and Settings bottom tabs (4 → 3); Fitness becomes a card on Today (steps +
  latest activity, tap → full Fitness screen); Settings moves under "More" (or a gear on Today). Categories becomes
  a section toggle in the Today list.
- **What it gains:** Today answers "how much / am I on track / did I move" in one screen, with quick log for
  habits (UX-30). Matches the M3 guideline of 3–5 primary destinations with room to grow (e.g. a future "Insights"
  tab).
- **Risks:** Today gets busier — needs strict ordering and the collapsible sections; fitness-first users lose a
  one-tap tab (mitigate: the Fitness card is right below the total and the full screen keeps its state).
  Touches navigation and `TopLevelDestination`; tests for nav.
- **Effort:** M (≈ 1–2 weeks: nav, Today card sections, More screen; Fitness screen reused unchanged).

### Direction B — One goals list, no domain tabs

```
┌──────────────────────────────┐
│ Goals                  ⇅  ⋮  │
│ [All ✓] [Screen time] [Fitness] [Personal]  ← optional filter chips (hidden with < 6 goals)
│ ╭──────╮ ┌────────┐ ┌────────┐│
│ │ 4,235│ │Social  │ │Vit D  ✓││  hero = first in user order
│ │of 8k │ │52/60m ⚠│ │ Done   ││  status sorting across domains (GOAL-16)
│ ╰──────╯ └────────┘ └────────┘│
│ ┌────────┐ ┌────────┐ ┌──────┐│
│ │Water +│ │German  │ │Rides ││
│ │ 5/8   │ │1h/2h   │ │1/3 wk││
│ └────────┘ └────────┘ └──────┘│
│ Not today & paused (2)    ▾  │
│ Completed one-offs (4)    ▾  │
│                     [+ Add ▾]│ → sheet: Limit an app · Category · Steps · Activity · Habit · Count · One-off
└──────────────────────────────┘
```

- **What it removes:** the "Screen time | Fitness | Personal" `PrimaryTabRow`, the per-domain empty states, the
  per-domain summary; the duplicate row list (UX-14). Domain becomes a property of a goal (icon/colour), not a
  place. The "Add" FAB opens a template sheet (UX-10/B), so the user no longer chooses a domain before adding.
- **What it gains:** one mental model ("my goals"), one ordering (GOAL-15 already stores an order per tab — it
  becomes one global order), urgent items first across domains. Banners (usage access, Health Connect) show only
  when a goal of that domain exists.
- **Risks:** with 15+ goals one grid is long — the optional filter chips and the collapsed sections cover it;
  "Personal" quick-log and measured goals mix (fine with the tile design, which already supports both). Reorder
  data migration (DataStore per-tab order → single order; no Room change). Notification deep links target a goal
  instead of a tab (better anyway).
- **Effort:** M (≈ 1 week: GoalsViewModel grouping, template sheet, order merge; tiles reused).

### Direction C — Progressive disclosure ("simple editor" by default)

```
┌──────────────────────────────┐     ┌──────────────────────────────┐
│ ✕  New habit           Save  │     │ ✕  Limit Instagram     Save  │
│ Name  [ Take vitamin D    ]  │     │ At most  [−]  30m  [+]       │
│ 💊 💧 📖 🏃 …  (1 row, scroll) │     │ 15m 30m 1h 2h                │
│ How often  [ Every day   ▾]  │     │ Every day ▾   Alert me ●     │
│ Amount     [ Done/not done▾] │     │ ─ More options ─────────── ▾ │
│ ─ More options ────────── ▾  │     │   (days, period dates, type) │
│   (days, reminder, unit,     │     └──────────────────────────────┘
│    step, "stay under", on)   │
└──────────────────────────────┘
```

- **What it removes:** ~30 always-visible controls in the personal editor and ~15 in the screen-time/fitness
  editors; per-chip hint paragraphs (kept as one dynamic summary line: "At most 30m every day; alerts at 80 % and
  100 %"); the Limit/Stay-under split (→ "At most" + "Alert me", UX-11).
- **What it gains:** the 80 % case (name + default schedule) becomes 2 taps + typing; advanced users keep
  everything one tap away. Editing an existing goal auto-expands "More options" if it uses non-defaults.
- **Risks:** hidden options are discovered less (mitigate with the summary line describing all current settings);
  UI tests for both states. No data-model change if the "Alert me" switch maps to LIMIT vs MAX_GOAL.
- **Effort:** S–M (≈ 3–5 days; form is already sectioned).

### Comparison

| | A: 3 tabs | B: one goals list | C: simple editor |
|---|---|---|---|
| Navigation layers | 3 → 2 | 3 → 2 (inside Goals) | unchanged |
| Destinations / tabs removed | Fitness, Settings (bottom) | 3 domain tabs | — |
| Controls removed from default view | header rows on Today (with UX-02) | duplicate list, summary | ~30 (personal), ~15 (others) |
| Risk | medium (Today density) | low–medium | low |
| Effort | M | M | S–M |
| Recommended order | 3rd (after validating B/C in use) | 2nd | 1st |

**Recommendation:** C first (cheapest, removes the most friction from the most frequent creation flow), then B
(removes a whole navigation layer and the duplicate list), then decide A after living with B for a few weeks —
B already makes the Goals tab the one place for everything goal-related, which reduces the need for Fitness as a
tab.

## Top 5 to act on

1. **UX-11 + Direction C — one vocabulary and a simple editor.** "At least" / "At most" + "Alert me"; never "rule";
   collapse advanced fields. Biggest clarity gain per hour. (S–M)
2. **UX-14 + Direction B — one goals list.** Remove the domain tabs and the duplicate row list; template "Add"
   sheet. Removes a navigation layer and half the Goals screen. (M)
3. **UX-30 / UX-29 — shorten the daily loop.** Clickable goals summary (or goal strip with quick log) on Today now;
   Quick Settings tile next; Glance widget after. (S → M)
4. **UX-04 + UX-20 + UX-25 — accessibility baseline.** Contrast-safe status roles in light/dark, toggleable switch
   rows, font-scale-proof ring/tiles/chart; JVM screenshot tests at 200 % (no instrumentation needed). (S–M)
5. **UX-21 + UX-02 — less for users who don't need it.** "Not now" hides fitness; 4 range chips instead of 7 and the
   total above the fold. (S)

Quick wins (≤ ½ day each, no decision needed): UX-12 stale "Categories tab" copy, UX-16 scrollable log sheet + undo,
UX-22 persisted "asked" flag, UX-03 refresh icon, UX-09 named colours, UX-24 12/24-hour clock.
