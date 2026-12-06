# ADR-0010: Distribution: sideload first, Play internal track for 1.0

- **Status:** accepted
- **Date:** 2026-11-30

## Context
The app is for one person and one Pixel 9. Play adds review steps for `PACKAGE_USAGE_STATS` (permissions declaration),
plus a Data safety form and a privacy policy.

> **Correction 2026-12-01 (review PROD-06):** `PACKAGE_USAGE_STATS` needs no Permissions declaration form; it is not
> in Play's sensitive-permissions list. The review steps come from the Health Connect permissions (Health apps
> declaration, added later by ADR-0015), the Data safety form and the privacy policy. The decision below is unchanged.
>
> **Update 2026-12-06 (review PROD-25):** the daily phone is a Pixel 8 Pro; "Pixel 9" below and in the workflows is
> the reference device profile (managed device, TESTING.md). A public Play launch is being prepared (review file 03:
> privacy policy on GitHub Pages, Health apps declaration for all four permissions, listing, rollout runbook in
> CICD.md); whether and when to go public is still the owner's PROD-01 decision. CI triggers are paused for now (see
> CICD.md).

## Decision
- M1–M3: install via `./gradlew installDebug` (USB or Wireless debugging).
- M5: Play **internal testing** track via `release.yml` (minutes to availability, auto-updates, no public listing).
- Moving history from the debug build (`.debug` app id) to the release build: export → import → device alias
  (DATA-01/08/09, ADR-0012). They are separate apps with separate databases.
- Public launch only if ever wanted (closed test with ≥ 12 testers for 14 days for personal developer accounts).

## Consequences
+ Zero friction while iterating. − Sideloaded builds can show "Restricted setting" for some special accesses
  (not for Usage access today); a Play build avoids that.
