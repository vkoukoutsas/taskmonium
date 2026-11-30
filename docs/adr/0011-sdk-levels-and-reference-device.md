# ADR-0011: compileSdk/targetSdk 37 (Android 17), minSdk 31, Pixel 9 as reference device

- **Status:** accepted
- **Date:** 2026-11-30

## Context
Requirement: target the latest Android version; the app is tested on a Pixel 9.
In Nov 2026 the latest stable platform is **Android 17 = API 37** (SDK package `platforms;android-37.0`; Android now
also ships minor SDK versions such as 37.1/37.2, which `compileSdk = 37` doesn't require).

## Decision
- `compileSdk = 37` with **minor level 2** (= compile against `platforms;android-37.2`), `targetSdk = 37`
  (in `gradle/libs.versions.toml` as `compileSdk` + `compileSdkMinor`, applied by the convention plugins).
  Update 2026-11-30 (INFRA-02b): Compose 1.13 / BOM 2026.11 requires compiling against ≥ 37.1, so the compile SDK
  moved from 37.0 to the newest stable minor, 37.2. targetSdk has no minor level.
- `minSdk = 31` (Android 12): every API we use exists there (`UsageEvents.Event.ACTIVITY_*` since 29,
  `AppOpsManager.unsafeCheckOpNoThrow` since 29, `ApplicationInfo.category` since 26), Material You dynamic color is
  always available, and the Pixel 9 (launched with Android 14, now on 17) is far above it. APIs newer than 31
  (e.g. `PackageManager.*Flags` overloads, API 33) are called behind `Build.VERSION.SDK_INT` checks, and lint's
  `NewApi` check (abortOnError) enforces that.
- Reference device: **Pixel 9 / API 37**, as the Gradle Managed Device `pixel9Api37` (ATD image, 4 KB pages like the
  retail phone) for automated tests, plus the physical phone for manual tests.

## Alternatives considered
- **minSdk 26** (like tastymonium): wider reach, but more compat branches for no benefit to a personal app.
- **minSdk 34** (Pixel 9 launch version): simplest, but excludes most other phones if the app is ever published.

## Consequences
+ Latest platform behaviour on the target phone; reproducible Pixel 9 emulator from the build.
− CI must install SDK 37 explicitly. − Each yearly platform release means a targetSdk bump task (check behaviour changes).
