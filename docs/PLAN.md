# Plan / roadmap

Deliver thin, tested slices. The backlog assigns owners' work by item ID. The [implementation review](IMPLEMENTATION_REVIEW.md) records the source baseline and why the order changed. Implementation, automated validation, device validation and hosted configuration have separate evidence.

| Sequence | Scope | Exit evidence |
|---|---|---|
| M0 · Foundation | Build, module structure, CI definitions | Completed locally |
| M1 · Tracking reliability | Restore safety, reporting consistency, permission and refresh recovery, GitHub and device checks | Trustworthy daily data and a verified OS recovery path |
| M2 · Categories and privacy controls | Category assignment journey; approved Do-not-track policy and migration; focused quality gates | A working category workflow and verified privacy behavior |
| M3 · Goals and limits | Rule editor and progress, target integrity, daily snapshots, notifications | App, category and total rules work together with stable history |
| M4 · Manual recovery, then automation | Export/import, source identity, same-phone recovery; optional mirror and device management after the manual gate | Repeatable restore and history preservation before automation |
| MF · Fitness (Health Connect) | Read-only Health Connect import of steps, walks, hikes and rides with full history, Fitness tab, Screen time / Fitness split, fitness goals and reminders | A week of steps and walks/rides matches the source apps; full history imported; fitness reminders arrive |
| MC · Custom goals | Goals the user defines and logs by hand (done or an amount, once or recurring), Personal tab, reminders with a notification action | A week of daily logging on the phone with reminders on time and no lost entries |
| M5 · Polish and distribution | Privacy/licensing, localization, accessibility follow-ups, signed release and optional Play distribution | Signed build smoke test and verified history recovery |

## M0 · Foundation (done)

INFRA-01/02 established the application ID, Gradle wrapper and first green build. INFRA-02b and INFRA-03/03b completed the toolchain and code-quality setup. Keep the stable Detekt upgrade as INFRA-03c.

## M1 · Tracking reliability (next)

- **Protect history first:** DATA-03 on disposable installations, TRK-14 for checkpoint gaps and incomplete event windows, and TRK-13 for permission/refresh errors. Preserve cached usage and distinguish stale, unavailable and empty data. No personal-installation destructive testing.
- **Make reports reconcile:** RANGE-01–09 are implemented. Prior automated evidence is recorded in [TESTING.md](TESTING.md). Complete RANGE-11/12/13 for date ownership, coverage and refresh, then confirm TRK-11 for foreground edge cases and system/uninstalled-app behavior.
- **Run validation in parallel:** start TRK-09's seven-day reference-phone run. Complete INFRA-04 hosted verification and INFRA-06 real navigation plus database CI coverage. Enable SET-02 tests, ship accurate privacy copy (SET-03a) and expose a reversible unhide path (SET-04).
- **Exit:** documented reference-device accuracy and known deltas, reliable launch and permission recovery, reconciled ranges, and a tested populated OS restore followed by safe refresh. An open evidence gap stays visible in the backlog.

## M2 · Categories and privacy controls

- **Categories first user-facing slice:** daily groups and Uncategorized, seeding once, drill-down, one-category assignment, CRUD and current-assignment history copy (CAT-01/02/03/05/06, DET-03). Defer optional category charts and temporal assignment history until the slice is usable. Gate dependent category rules on CAT-07/GOAL-11.
- **DNT decision and migration:** settle cutoff, include/exclude behavior and the first Room migration with INFRA-14 and DATA-06 planning. DNT-01–08 and DNT-10 ship together after transaction, race, re-ingestion and database/WAL checks. Do not promise erasure before those checks. An archive feature may move ahead if the user needs a device or build migration.
- **Quality:** enforce module dependencies (INFRA-05), baseline and gate coverage (INFRA-08), profile long ranges (RANGE-14) and check accessibility on core journeys (A11Y-01). Treat pickups as a follow-up (TRK-06).
- **Exit:** group and reassign real apps on the reference phone. The chosen DNT policy retains only its stated data and cannot revive removed detail. Other and Uncategorized are clearly explained, and totals reconcile under the documented range basis.

## M3 · Goals and limits

- Ship typed targets and safe category deletion (GOAL-11 and CAT-07) before enabling category rules. Ship the editor and progress (GOAL-02/01), independent rule regression (GOAL-09), and App Detail progress (DET-05). Reuse the rule editor for DET-04.
- Finalize snapshots and coverage rules (GOAL-10) before history and streaks (GOAL-03). Add Today summary/badges, RANGE-10 and notifications after the rule workflow works. Measure notification delay before considering predicted scheduling. Blocking remains optional (GOAL-07).
- **Exit:** concurrent app and category limits show consistent progress. Permission loss is visible, target deletion stays safe, edits cannot revise closed-day results and alerts are deduplicated.

## M4 · Data portability

- **Phase A:** DATA-04/05/06, DATA-01/08/09a/14/18. Include DATA-16 if category/rule data exists. Coordinate provenance and the first supported migration with INFRA-14. Test OS transfer again (DATA-03) after changing provenance. Keep the OS backup policy (DATA-17).
- **Phase B:** mirror, weekly archives, optional aliases and device filters, provider guide and later retention (DATA-07/15/09/10/13/02). Only start after manual recovery works. DNT-09 must protect local privacy choices whenever DNT and portability are both available.
- **Exit for Phase A:** export and restore to a reinstall, then import twice and refresh without duplication or history loss. Verify second-phone restore with the same evidence. Phase A can move earlier if recovery is needed before M2 or M3.

## MF · Fitness from Health Connect (implemented 2026-11-30; device verification FIT-15 open)

Spec: [features/fitness.md](features/fitness.md) · [ADR-0015](adr/0015-health-connect-fitness-source.md) · backlog FIT.

- **Placement:** additive, so it can run next to M4. Fitness history is a copy of Health Connect and can be
  re-imported, so it doesn't add to the history risk M4 protects. Its schema change follows whichever of GOAL-10 or
  DATA-06 lands first; each stays a separate additive migration.
- **Order:** data first (FIT-01–07: adapter, permissions, schema, hourly steps, sessions, historic import, catch-up
  sync), then rules (FIT-12), then UI (FIT-10 navigation split, FIT-08 Fitness tab, FIT-13 Goals split), then
  notifications (FIT-14), then FIT-09/11 and device verification (FIT-15).
- **Gates:** JVM tests for every step; the v3 → v4 migration on the JVM before install; the device migration test
  waits for the TRK-09 freeze to lift. Back up the phone's database before installing the first fitness build.
- **Exit:** a week of daily steps and walks/rides matches the Fit and watch apps within explained differences;
  the full Health Connect history is imported and survives an interrupted import; fitness goals and reminders work
  next to screen-time ones without either domain's failure silencing the other.

## MC · Custom goals (proposed 2026-12-01; decisions D1–D10 open)

Design and plan: [features/custom-goals.md](features/custom-goals.md) · backlog CUS.

- **Placement:** additive, after the goal tiles (GOAL-13–16). Custom goals are rules in a third area with entries
  logged by hand, so they reuse tiles, order, statuses and reminders.
- **Order:** model and schema v5 (CUS-01/02), repository and evaluation (CUS-03/04), editor and Personal tab
  (CUS-05–07), reminders and the notification action (CUS-08/09), one-off life cycle (CUS-10), device week (CUS-13).
- **Gates:** JVM tests for every step and the v4 → v5 migration on the JVM; the device migration test waits for the
  TRK-09 freeze. Unlike fitness data, entries can't be re-imported from anywhere, so they need backup (Android
  backup now, CUS-12 export with M4).
- **Exit:** a week of daily use on the Pixel 8 Pro: vitamins, water and a one-off goal logged from the app and the
  notification, with reminders on time and no lost entries after an update.

## M5 · Polish and distribution

- Finish remaining accessibility/localization and UX polish, release privacy material and licenses (SET-03), then sign and verify a release-like install and restore (REL-08). Verify actual merged manifest and backup policy before external declarations (REL-05/07). Play setup (REL-01–04) applies if choosing Play distribution.
- Pull logging, StrictMode, compiler reports, screenshot suites or benchmarks forward when they solve a demonstrated problem. Keep the configurable day cutoff (SET-05) pending its cross-feature time policy.
- **Exit:** a signed install on reference hardware opens, preserves history through the supported migration/restore path and can be distributed through the chosen channel.

## Execution plan for the open items (2026-12-07)

Remaining code work, in order, for one implementer working without a phone. It lists only work that is still open;
items whose code is done and that only wait for a device check go to the final test bundle (step 6).

**Rules for every step**
- One backlog item (or sub-step) per commit; message `<ID>: <what>`. Stage only the files you changed
  (`git add <paths>`, never `git add -A`): other contributors may have uncommitted work in the tree.
- Before each commit: `.\gradlew.bat spotlessApply detekt`, the smallest relevant JVM test task, then the JVM suite
  `.\gradlew.bat testDebugUnitTest :core:model:test :core:portability:test`. Report test, failure and skip counts.
- No instrumentation, managed-device or `androidTest` runs, and no install on the phone (AGENTS.md, TRK-09 freeze).
  Compiling `androidTest` sources is fine. Write JVM or Robolectric tests; add every device check to step 6.
- A Room schema change needs a migration, a `MigrationJvmTest`, the androidTest `MigrationTest` list,
  a [DB_MIGRATION_PLAN.md](DB_MIGRATION_PLAN.md) row and a schema history comment. Never destructive migration.
- No `INTERNET` permission, no network or account code. User-visible text goes to `strings.xml` in English and Greek.
- When a decision is needed, make the smallest reasonable assumption, record it as an `A-<ID>` row in
  [ASSUMPTIONS.md](ASSUMPTIONS.md) and continue. Never invent the feedback address (PROD-11) or Play settings.
- After each item, update its BACKLOG row: what was done, the tests, and "device check: final bundle". Once the row is
  ☑ / ✓, move it unchanged to [BACKLOG-ARCHIVE-IMPLEMENTED.md](BACKLOG-ARCHIVE-IMPLEMENTED.md) (analysis only; never a
  source of next items).

### Step 0 · Bring BACKLOG statuses up to date (S)
- REV-01 to REV-22 and REV-26 have commits but their rows still say ☐ (REV-01 ◐). Compare each commit
  (`git log --grep '^REV-NN'`) with the row's acceptance criteria. Mark done sub-points; list any missing sub-point
  in the row and fix it in step 1. Known gap: REV-16's feedback address is still the placeholder (owner input).
- TRK-11 has a partial commit (device-close boundaries). Mark it ◐ and note what is left (step 3).
- HCD-04 to HCD-14 are ☐, but the code has routes, sleep stages, health records, laps, series summaries, cycle data and
  `deleted_in_hc_ms`. Check each row against the code, set the true status, and move real gaps to step 3.
- ACH-02's summary notification "waits for ACH-04": check whether ACH-04 landed it; if not, add it to step 3.

### Step 1 · Finish the review items (REV)
1. **REV-23** (accessibility, 200 % font) and **REV-24** (copy, cards, Categories parity, Data & backup layout). The
   working tree may hold uncommitted changes for both (EmptyState, CategoryUi, CategoryBreakdown, RuleTiles,
   HiddenAppsScreen, AchievementsScreen, Today, Categories, Fitness, onboarding strings). If those changes are still
   uncommitted and not yours, ask the owner before touching these files; otherwise finish and commit them.
2. **REV-25** (Goals tab: Combined editor history and badges, read-only progress sheet for non-personal tiles, group
   filter chips, Achievements shortcut, editor drafts in `SavedStateHandle`). Keep C9 (Combined tab stays).
3. Any sub-point step 0 found missing in REV-01 to REV-22.

**Done 2026-12-08:** REV-23, REV-24 and REV-25 are committed. The audit of REV-01 to REV-22 found no missing code:
REV-01 waits only for the instrumented `UsageSessionDaoTest` (freeze, step 6) and REV-16 only for the real feedback
address (owner, PROD-11).

### Step 2 · Finish translation (I18N-01, REV-19 remainder)
**Done 2026-12-08** (A-I18N-02): `Texts` / `TextsHolder`, `Msg` notification sentences, core:work channels, the
parity test over every module and lint `MissingTranslation` = error. The `Amounts.number` calls left in the UI only
format numbers. Open: native Greek review (owner) and the Greek notification pass in step 6.
1. Remove the last English built below the UI: `core:model` `Amounts` / `RuleTexts` ("steps", "times", "Steps",
   "Walking & hiking"), `Durations.format` ("2h 05m"), about 36 literals in `core:domain` (notification and reminder
   texts) and about 18 in `core:work` (channel names and descriptions, `PUBLIC_TITLE`). Use the `Texts` interface
   planned in A-I18N-01: English default in `core:model` for JVM tests, a resource-backed implementation injected by
   the app, plurals there. Replace the 10 remaining `Amounts.*` calls in `feature:*` and `core:ui`.
2. Add an EN/EL key-parity JVM test over every module's `strings.xml`, then make lint `MissingTranslation` an error in
   the convention plugin. Mark I18N-01 and REV-19 done (native Greek review stays an owner task).

### Step 2b · Sparse syncs (SYNC-01, owner request 2026-12-08)
Before step 3: the throttled on-open refresh, the Changes-first Health Connect delta and the 6-hour background schedule
described in the SYNC-01 row. The owner lifts the freeze once steps 2 to 4 are done.
**Done 2026-12-08** (A-SYNC-01). Device checks for step 6: opening a tab twice within two minutes reads screen time
once; Fitness reads Health Connect at most every half hour unless pulled; the background Health Connect job runs while
the phone is idle; fitness goal notifications still arrive between 07:00 and 22:00.

### Step 3 · Remaining feature gaps (code only)
| Item | Open work |
|---|---|
| TRK-11 | JVM replay fixtures for PiP, travel (zone change), stale resume, quick lock/unlock and fast app switching; define overlap accounting in [USAGE_TRACKING.md](USAGE_TRACKING.md); system-surface defaults |
| HCD-04…14 | Only the gaps step 0 finds |
| GOAL-08 | The min-goal celebration notification (reminder part is done) |
| GOAL-20 | "Provisional" label on history windows that are not final yet (GOAL-03 history exists now) |
| GOAL-18 | JVM tests for DST and zone-change backfill |
| RANGE-10 | Goals part: per-day results over the selected period |
| CAT-02 | Suggestion chip that offers a category for apps seen after seeding |
| CAT-05 | Manual category reorder (or record in ASSUMPTIONS that the time sort replaces it) |
| INFRA-14 | Done 2026-12-08 (CI schema check, restored-v1 ingestion JVM test) |
| INFRA-08 | Done 2026-12-08 (`core:data` 81.5 %, gate 80 %) |
| DATA-14 | Mirror status row: only together with DATA-07, so it stays open |

### Step 4 · Day cutoff (SET-05, L)
Implement [features/day-cutoff.md](features/day-cutoff.md) in its outline order: `DayBoundary` in `core:model`,
`UsagePeriod` and `ClockSnapshot`, instant-range twins of day-column queries, goal windows and finalization, the setting
and manifest field, then the listed JVM tests. No schema change. Do it last among code items: it touches every
day-based query.

### Step 5 · Not for the implementer
- **Owner or hosted:** INFRA-04 (hosted CI evidence), REL-01…09 (Play, signing, Fastlane, yearly `targetSdk`),
  REL-10 `Gemfile.lock` (deferred to Play setup), PROD-11 feedback address, Pages publication for SET-03,
  native Greek review.
- **Deferred by decision:** TRK-07, GOAL-07 (ADR-0009), CAT-08, INFRA-03c (waits for Detekt 2.0.0 stable).
- **Phase B portability**, only after DATA-18 passes on a device (M4): DATA-07 mirror, DATA-12 encryption,
  DATA-09 device aliases, DATA-13 provider guide.
- INFRA-09 (Baseline Profile and Macrobenchmark): optional, P3. Its measurements need a device.

### Step 6 · Final test bundle (after the code steps, once the owner lifts the freeze)
Run once, on a disposable install or the managed `pixel9Api37` device unless a check names the Pixel 8 Pro. Back up
the phone's database before installing. Record results in [TESTING.md](TESTING.md) and close the rows.
1. `connectedDebugAndroidTest` and `pixel9Api37DebugAndroidTest`: `MigrationTest` from v1 through v15 with populated
   data, DAO tests waiting on the freeze (RANGE-11/12, CAT-02, UsageSessionDao), the app navigation journey (INFRA-06).
2. TRK-09 sign-off (seven-day comparison), then the phone checks: FIT-15, HCD-15, CUS-13; CMB-07 repeat counts;
   GOAL-06b notification lag; RANGE-14 Year-view timing; DATA-01 export timing; DNT-05 WAL cleanup with active readers.
3. Restore paths: DATA-03 (Android backup and device transfer), DATA-18 (reinstall, repeated import, second phone),
   DATA-08 / DATA-09a (import a real export, reinstall then import), REL-08 (signed release-like install and restore).
4. UI on hardware: A11Y-01 (TalkBack, 200 % font, touch targets), DES-03 launcher icon, SET-04 Key Chain check,
   Greek UI pass (including one notification of each kind and the channel names under Settings > Notifications), and
   the device checks of every REV item from steps 0–1.

## Later

Keep Phase 2 product epics in [BACKLOG.md](BACKLOG.md). Google SSO belongs with hosted sync or hosted web identity. Local usage, goals and file recovery stay available offline.
