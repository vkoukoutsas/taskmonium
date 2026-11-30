# ADR-0006: GitHub Actions + Fastlane

- **Status:** accepted
- **Date:** 2026-11-30

## Context
Reuse the pipeline proven in tastymonium. Instrumented tests should run on the reference device profile (Pixel 9, API 37).

## Decision
- `ci.yml` (lint, unit tests, debug + R8 release build) on every PR.
- `instrumented-tests.yml` with the **Gradle Managed Device `pixel9Api37`** (device definition lives in the build).
- `release.yml` on tags → signed AAB → Fastlane → Play internal track; `promote.yml` manual.

## Alternatives considered
- **reactivecircus/android-emulator-runner:** device defined in YAML; GMD keeps it reproducible locally too.
- **Bitrise / Codemagic:** extra vendor.

## Consequences
+ Same commands locally and in CI. − Runners must install SDK 37 explicitly (step in every workflow).
