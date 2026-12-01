# Decisions summary: product review 2026-12

For the product owner. One page of the decisions the review needs, in priority order. Each links to the findings
with evidence and full options. Nothing has been implemented. Review baseline: commit `3b77a8c`, version 0.1.0 plus
custom goals.

| Area file | Findings |
|---|---|
| [01 Architecture, tech debt, performance](01-architecture-tech-debt-performance.md) | ARCH-01..18 |
| [02 Security, privacy, resilience](02-security-privacy-resilience.md) | SEC-01..09, RES-01..08 |
| [03 Production readiness](03-production-readiness.md) | PROD-01..25 + phased checklist |
| [04 UX review and simplification](04-ux-review-simplification.md) | UX-01..33 + directions A/B/C |
| [05 Long term and monetization](05-long-term-monetization.md) | LT-01..10, MON-00..12 |

## The picture in five lines

1. **The foundation is sound:** offline, minimal exported surface, R8, no secrets, real migrations, current toolchain.
2. **The biggest risk is losing the user's history:** no backup the user controls, Room deletes a corrupted database,
   no rollback after a failed migration, gaps recorded as 0 minutes (RES-01/02/05/08).
3. **The owner can't see failures:** no crash/ANR or worker diagnostics without network (RES-04).
4. **The app has grown complex:** three navigation levels, two words for "at most", 27–50 controls per editor, every
   goal shown twice (UX-01/11/12/14); the code mirrors it (one rule type for three domains, ARCH-01/02).
5. **Play launch is weeks away, not days:** closed test with 12 testers for 14 days, health declaration, privacy
   policy, listing assets, a release-workflow bug (PROD-01/03/04/09/13).

## Decisions, in priority order

### D-1 Launch target (PROD-01, PROD-13, PROD-16)
- **A)** Public Play launch: closed test (12 testers × 14 days), all blockers in 03. **B)** Internal testing track only
  for now (you and a few people). **C)** Sideload / GitHub releases only.
- **Recommendation:** B now, A after export/import (D-2) and the data-safety work (D-3). Your own history only moves
  to the Play build once export/import exists.

### D-2 Data safety before features (RES-08, RES-01, RES-02, RES-03, SEC-05)
- **A)** Quick database copy ("Back up now" to a folder you choose, same-app restore) + rename-not-delete on
  corruption + copy before each migration, then the open export format. **B)** Only the full export format (M4).
  **C)** Rely on Android backup.
- **Recommendation:** A, before any new feature. Needs: do export/import ship before production? (recommended yes).

### D-3 Health data and backup (SEC-01, SEC-03, ARCH-09, PROD-03)
- Should health and personal-goal data go to Google cloud backup? **A)** Keep (simple, verify policy). **B)** Move
  fitness to a separate file excluded from cloud backup and re-import from Health Connect after restore.
- Keep the history and background Health Connect permissions (hardest to justify to Play)? Mirror deletions from
  Health Connect, or keep imported data forever? Add "Delete my data" in-app?
- **Recommendation:** B; keep both permissions with written reasons; mirror deletions within the sync window; add
  in-app delete.

### D-4 Failure visibility (RES-04)
- **A)** On-device diagnostics (exit reasons, crash file, last worker results) with a "Share report" button.
  **B)** ACRA with an e-mail sender. **C)** Play vitals only.
- **Recommendation:** A + Play vitals. No network needed.

### D-5 Simplification direction (UX directions A/B/C, UX-11, ARCH-01)
- **C)** Simple editor with "More options" (S–M). **B)** One goals list without domain tabs, "Add" offers goal types
  (M). **A)** Three tabs "Today · Goals · More", Fitness as a card on Today (M).
- One vocabulary: "At least" / "At most" + an "Alert me" switch, instead of Limit / Stay under.
- **Recommendation:** C → B → A in that order, with the vocabulary change first. Pairs well with the per-domain
  rule refactor (ARCH-01/02) before any new domain.

### D-6 Battery and performance budget (ARCH-05, ARCH-03/06/07)
- Is a limit warning up to ~60 min late acceptable when far from the limit? How many years of history must stay
  fast; do you want a retention setting?
- **Recommendation:** schedule the 15-min check only when notifying rules exist; measure with 300k sessions on the
  JVM before optimizing queries; no retention limit by default.

### D-7 Monetization (MON-00..12, LT-09)
- **Path A)** Free app + one-time "Pro" ($4.99, launch $2.99) + supporter tiers, all via Play Billing.
  **Path A′)** Same split sold as a separate paid key app, keeps INTERNET out of the manifest.
  **Path B)** (optional) open source + F-Droid + donations. **Path C)** (optional) no-cost extras: Play Pass interest,
  promo codes. Ads and affiliates rejected.
- Free forever: tracking, full history, do-not-track, manual export/restore. Pro: widgets, insights, weekly report,
  themes, automatic backup, multi-device merge. Open: limit free goals to 3, or unlimited?
- Billing library adds network permissions to the manifest (undocumented; test removal on a spare phone).
- **Recommendation:** decide after 1.0 is stable; plan Path A or A′ now so free features are never moved behind a
  paywall later (LT-09 public promises).

### D-8 Localization (ARCH-13, UX-24, PROD-17)
- About 117 `Text("…")` literals in screens and ~530 user-visible strings overall, including texts built in model
  and domain code. **A)** English only at launch, move strings to resources gradually. **B)** Externalize all before
  launch and add one or two languages.
- **Recommendation:** A, but externalize before launch so plurals and the 12/24-hour clock are correct.

### D-9 Roadmap shape (LT-01..08, ARCH-01)
- Year 1: finish 1.0, widgets / Quick Settings tile, weekly report. Year 2: insights, Wear OS, local web viewer.
  Year 3: file-based multi-device merge, encrypted backup, family. Are more tracking domains coming?
- Risk: Android developer verification (from 2026-09-30 in four countries, global 2027) affects F-Droid / sideload.

## Do without a decision (quick wins and hygiene)

- ~~Fix `release.yml` (save the AAB before uploading) and the local versionCode clash with v0.1.0 (PROD-13).~~
  Done 2026-12-01: artifact step + documented first-upload procedure.
- ~~Correct CICD.md: usage access needs no Play declaration (PROD-06).~~ Done 2026-12-01 (CICD.md, ADR-0010 note).
- ~~Log sheet: make it scroll; undo for deleting an entry (UX-16).~~ Done 2026-12-01. ~~Notification "Allow" after a prior denial (UX-22).~~ Done 2026-12-01 (asking in
  context still open).
- ~~Stale "Categories tab" text in the editor (UX-12)~~ done 2026-12-01; ~~dark window theme to avoid the white
  flash (PROD-19)~~ done 2026-12-01.
- ~~JVM (Robolectric) tests for `UsageSessionDao.replaceFrom`, range queries and `core:work` (ARCH-12)~~ done
  2026-12-01 (rule-check worker, history import worker and log receiver still untested).
- ~~CI guard that fails if the merged manifest gains INTERNET (SEC-09)~~ done 2026-12-01; ~~pin Actions by SHA
  (SEC-06)~~ done 2026-12-01.
- ~~Accessibility baseline: status colors with contrast in both themes (UX-04), switch state for TalkBack
  (UX-20)~~ done 2026-12-01.
- The rest of UX's six quick wins are listed at the end of file 04.

## Still unverified

Play's health-data policy on Android backup; whether the GitHub repo is public (mapping file on releases); database
growth per year; Room's corruption behavior (from docs, not reproduced); billing without the INTERNET permission;
screen measurements and contrast ratios (from code, not a device). Device checks wait for the TRK-09 freeze to end
(not before 2026-12-07).
