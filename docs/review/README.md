# Product review 2026-12 (for the product owner)

- **Started:** 2026-12-01, at commit `3b77a8c` (version 0.1.0 + custom goals CUS-01..10).
- **Brief from the owner:** review the design against the features (tech debt, security, resilience, performance);
  list what is needed to be production ready; review the UI/UX and how to simplify the app; think about the long
  term and how to monetize **without subscriptions and ideally without license fees**, using approaches proven in
  the Android community. **No implementation.** Prepare actions, choices and options so the owner can decide.
- **Method:** each area is reviewed separately and saved here finding by finding (intermittent saves). A finding
  has an ID, evidence (file:line or doc), impact, options with trade-offs, a recommendation and an effort estimate.
  Nothing in the code was changed by this review.

## Files and progress

| File | Area | Status |
|---|---|---|
| [01-architecture-tech-debt-performance.md](01-architecture-tech-debt-performance.md) | Design, tech debt, performance | done (ARCH-01..18) |
| [02-security-privacy-resilience.md](02-security-privacy-resilience.md) | Security, privacy, resilience, data safety | done (SEC-01..09, RES-01..08) |
| [03-production-readiness.md](03-production-readiness.md) | Actions to ship on Google Play | done (PROD-01..25) |
| [04-ux-review-simplification.md](04-ux-review-simplification.md) | UI/UX review and simplification | done (UX-01..33) |
| [05-long-term-monetization.md](05-long-term-monetization.md) | Long-term view and monetization options | done (LT-01..10, MON-00..12) |
| [00-decisions-summary.md](00-decisions-summary.md) | One page of decisions for the owner, written last | done (D-1..D-9) |

## Implementation progress

After the review, the findings marked "Decision needed: no" are being done one commit each (title `<ID>: …`); each
done finding has a **Status:** line under it. As of 2026-12-01 (JVM suite: 326 tests, 0 failed, 0 skipped):

| Area | Done |
|---|---|
| 01 Architecture | ARCH-02 (A), ARCH-03 (A: measured; C: stored `is_start`, schema 6), ARCH-04, ARCH-05 (A: the rule check only while a goal can notify; the hourly ingestion stays), ARCH-06, ARCH-07 (A + date-only consumers), ARCH-08, ARCH-10 (A; B needs an emulator), ARCH-11, ARCH-12, ARCH-15 (A; B waits for ARCH-14's migration), ARCH-16 (A+B; C needs icon sources), ARCH-17 |
| 02 Security / resilience | SEC-06, SEC-08, SEC-09, RES-01, RES-02, RES-03, RES-04 (A), RES-06, RES-07 (tests; clock-ahead rule A), RES-08 (quick copy; the open export format is open) |
| 03 Production | PROD-02 (REL-09), PROD-03 (decided A), PROD-04 (A: `site/`, not published yet), PROD-06, PROD-07 ([PLAY_DECLARATIONS.md](../PLAY_DECLARATIONS.md)), PROD-09 (text; graphics open), PROD-10 (B + policy link and feedback), PROD-11 (A decided; placeholder address), PROD-12 (B for fitness), PROD-13, PROD-14 (part: CHANGELOG), PROD-19, PROD-22, PROD-25 (part) |
| 04 UX | UX-03, UX-04, UX-05 (A), UX-06, UX-07, UX-09, UX-10 (A), UX-11 (A+C), UX-12, UX-13, UX-14 (A), UX-16, UX-17, UX-19 (A), UX-20, UX-22, UX-24, UX-25, UX-27, UX-31, UX-32, UX-33 |

Batch of 2026-12-06 (ARCH-02, UX-05, UX-25, UX-19, PROD-10, weekly backup, the 300k measurement, these docs): one
commit per bundle with targeted JVM tests; the full JVM suite runs once at the end of the batch, device checks
after the TRK-09 freeze.

Second batch of 2026-12-06 (ARCH-03 C, PROD-04/10/11 links and policy, PROD-12 B, PROD-09 text, PROD-22/25 docs,
ARCH-07 rest, CI triggers paused): one commit, JVM tests written but not run; testing, debugging and the phone install
come next, together.

On 2026-12-01 the owner decided D-1..D-9 as recommended ([00-decisions-summary.md](00-decisions-summary.md)). The
decided code work (D-2 A, D-4 A, D-5 vocabulary + C + B, D-6) is in one commit, compiled with targeted JVM tests;
the full JVM suite, instrumented tests and device checks for it are pending.

Still waiting for something:

| Finding | Waits for |
|---|---|
| RES-08 open format | its own work item (M4); the quick copy is done |
| D-3 code (separate fitness file, deletion mirroring, "Delete my data") | its own work item (new database file and migration path) |
| ARCH-03 C (from the D-6 measurement) | the next Room migration: a stored `is_start` flag (Year view ≈ 3.7 s at 100k sessions a year, JVM) |
| D-5 Direction A, ARCH-01 | a later decision |
| ARCH-15 B | ARCH-14's migration (batched, needs a Room schema change) |
| ARCH-10 B | an emulator run (startup measurement) |
| ARCH-16 C | replacement icon sources for `icons-extended` |

Device checks for the UI items (UX-06, UX-10, UX-11, UX-13, UX-14, UX-27, UX-31, UX-32, UX-33 and earlier, Data &
backup, Diagnostics) are pending until the TRK-09 freeze ends (not before 2026-12-07).
## Finding format

```
### <AREA>-<nn>: <short title>
- **Severity / value:** high | medium | low   · **Effort:** S | M | L
- **Evidence:** file:line, doc section, or measurement
- **Why it matters:** …
- **Options:** A) … B) … C) … (trade-offs for each)
- **Recommendation:** …
- **Decision needed from the owner:** yes/no — the question
```

## How to continue in a later session

1. Read this file and each area file's "Progress" line at its top: it says which parts of the app were covered.
2. Continue the areas marked *in progress* from where their progress line stops; append new findings with the
   next free ID.
3. When all areas are *done*, write `00-decisions-summary.md`: the decisions in priority order, each with the
   options and the recommendation, linking back to the findings.

Constraints that still apply: no instrumentation on the owner's phone before TRK-09 ends (not before 2026-12-07); no
network, account or sync without an explicit product decision; real Room migrations only.
