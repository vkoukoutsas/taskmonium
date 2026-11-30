# Taskmonium (Android)

Know where your phone time goes. Taskmonium tracks how long you use each app **every day**, using native Android APIs
(Kotlin, Jetpack Compose, Room, WorkManager, Hilt). Everything stays on the phone: no account, no server, no
INTERNET permission.

Coming next: **time ranges** (last 24 h / 48 h / 7 days, and calendar weeks, months, years), **do-not-track
apps** (only a daily total kept, shown as "Other"; detailed history erased), **categories** (group apps, time per group), **goals & limits** (daily caps with warnings, minimum
goals with streaks) and **data portability** (export and an auto-updated backup folder in an open format, for cloud
backup, a web platform and import on other phones).

> **Status:** milestone **M1** (daily tracking) is code-complete and builds: `assembleDebug`, `assembleRelease` (R8),
> `testDebugUnitTest` (39 tests, all green) and `lintDebug` all pass. Categories and goals have their data model and
> logic in place and placeholder screens. Next step: a week of real use on the Pixel 9 compared with Digital
> Wellbeing (TRK-09).

**Target:** Android 17 (compileSdk/targetSdk **37**), minSdk 31. **Reference device: Pixel 9.**

## Start here

| If you want to… | Read |
|-----------------|------|
| Know **which Android APIs can track usage**, and the trade-offs | [docs/USAGE_TRACKING.md](docs/USAGE_TRACKING.md) |
| Read the **export file format** (for backups, web platform, other tools) | [docs/EXPORT_FORMAT.md](docs/EXPORT_FORMAT.md) |
| Understand every folder/file and *why* | [docs/PROJECT_GUIDE.md](docs/PROJECT_GUIDE.md) |
| See the architecture & module graph | [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) |
| Know what gets built when | [docs/PLAN.md](docs/PLAN.md) |
| Pick the next task | [docs/BACKLOG.md](docs/BACKLOG.md) |
| Screens, navigation, theming | [docs/DESIGN.md](docs/DESIGN.md) |
| CI/CD, signing, Play | [docs/CICD.md](docs/CICD.md) |
| Write tests, Pixel 9 emulator | [docs/TESTING.md](docs/TESTING.md) |
| Formal decisions | [docs/adr/](docs/adr/) |
| Per-feature specs | [docs/features/](docs/features/) |

## Prerequisites

- **Android Studio** 2026.2.2 or newer (bundled JDK; for terminal builds set `JAVA_HOME` to its `jbr` folder).
- Android SDK **Platform 37.2** (`platforms;android-37.2`): SDK Manager → SDK Platforms → Android 17 (show package
  details → 37.2). Compose 1.13+ requires compiling against 37.1 or newer.
- Toolchain (pinned): Gradle 9.7.1 (wrapper), AGP 9.3.1 (built-in Kotlin), Kotlin 2.4.21, KSP 2.3.14.
- Optional: Ruby 3.x + Bundler for Fastlane releases.

## Run it on your Pixel 9

1. On the phone: **Settings → About phone → tap "Build number" 7×**, then **Settings → System → Developer options →
   USB debugging** (or **Wireless debugging**, then pair with Android Studio's "Pair devices using Wi-Fi").
2. Connect, then:
   ```powershell
   ./gradlew installDebug
   ```
   (or press ▶ Run in Android Studio with the Pixel 9 selected). The debug app is called *Taskmonium* with the id
   `com.vkoukoutsas.taskmonium.debug`.
3. Open it → **Allow usage access** → turn on *Permit usage access* for Taskmonium → press Back. Today fills with the
   last days the OS still remembers (up to about a week).

Shortcut for testing: `adb shell appops set com.vkoukoutsas.taskmonium.debug GET_USAGE_STATS allow`

No phone at hand? Use the managed **Pixel 9 / API 37** emulator for tests (`./gradlew pixel9Api37DebugAndroidTest`),
or create a Pixel 9 + "API 37 Google Play" virtual device in Android Studio's Device Manager.

## Everyday commands

```powershell
./gradlew assembleDebug                   # debug APK -> app/build/outputs/apk/debug/
./gradlew installDebug                    # build + install on the connected Pixel 9
./gradlew testDebugUnitTest :core:model:test   # all JVM unit tests (fast)
./gradlew lintDebug                       # Android lint (NewApi etc. fail the build)
./gradlew spotlessApply                   # auto-format Kotlin + Gradle files (ktlint); CI runs spotlessCheck
./gradlew detekt                          # Kotlin static analysis (config/detekt/detekt.yml)
./gradlew :app:assembleRelease            # R8-minified release build (unsigned without keystore.properties)
./gradlew pixel9Api37DebugAndroidTest     # instrumented tests on the managed Pixel 9 emulator
./gradlew connectedDebugAndroidTest       # instrumented tests on the connected phone
```

## Repository layout (short version)

```
app/              composition root: Application (schedules ingestion), MainActivity, navigation, signing, Pixel 9 managed device
build-logic/      Gradle convention plugins (shared build config)
core/             model, common, usagestats (OS APIs), database, datastore, data (ingestion + repositories),
                  work (WorkManager), domain (goals evaluation, category grouping), designsystem, ui, testing
feature/          onboarding, today, appdetail, categories (M2), goals (M3), settings
config/           detekt config
docs/             usage-tracking options, plan, backlog, architecture, design, CI/CD, testing, ADRs, feature specs
fastlane/         Play release automation + store listing text
.github/          CI, Pixel 9 instrumented tests, release, promote, Dependabot, templates
```
