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

## Later

Keep Phase 2 product epics in [BACKLOG.md](BACKLOG.md). Google SSO belongs with hosted sync or hosted web identity. Local usage, goals and file recovery stay available offline.
