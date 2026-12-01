# CI/CD

Same pipeline design as tastymonium, minus Firebase. All workflows live in `.github/workflows/`.

| Workflow | Trigger | Does | Secrets |
|----------|---------|------|---------|
| `ci.yml` | every PR + push to main | install SDK 37 → lint → unit tests → debug APK → **R8 release build** → upload reports, APK, lint SARIF | none |
| `instrumented-tests.yml` | nightly, manual, push to main | `pixel9Api37DebugAndroidTest`: Gradle Managed Device, **Pixel 9 on Android 17**, ATD image, KVM | none |
| `release.yml` | tag `vX.Y.Z` | versionCode from tag → signed AAB → workflow artifact (AAB + mapping, 90 days) → Fastlane → Play **internal** track → GitHub Release (AAB + mapping) | `production` environment |
| `promote.yml` | manual | move the same binary internal → alpha/beta/production (staged rollout) | `production` environment |

## Why SDK 37 is installed in CI
GitHub's Ubuntu runners preinstall an Android SDK that often lags behind the newest platform. Each workflow runs
`sdkmanager "platforms;android-37.2"` before building. Android 17 ships minor SDK releases (`android-37.0`, `37.1`,
`37.2`...); we compile against 37.2 because Compose 1.13+ requires at least 37.1.

## Versioning
- `versionName` = tag without `v` (`1.2.3`), and `versionCode` = `MAJOR*1_000_000 + MINOR*1_000 + PATCH`.
- Local builds: the current version with `-dev`, now `0.1.0-dev` / `1000` (raised 2026-12-01 for the usage,
  time-range, fitness and goal-tile features). Bump the fallback in `app/build.gradle.kts` with each minor or
  major step. Debug builds add `-debug` and the `.debug` applicationId suffix.
- **Never upload a locally built AAB to Play.** The local fallback `versionCode` equals the code of the matching tag
  (`1000` = `v0.1.0`), so a local upload would use up that code and CI's upload of the tag would be rejected. The
  fallback is not lowered, because sideloaded builds on the phone would then be downgrades.

## First Play upload (REL-03)
The Play Publishing API can't upload to an app that has never had a build, so the first tag's Fastlane step fails.
That is expected: `release.yml` saves the signed AAB and `mapping.txt` as a workflow artifact **before** the upload.
1. Create the app in Play Console (applicationId `com.vkoukoutsas.taskmonium`, never changes).
2. Push the first tag (owner only). When the run fails at "Upload to Play", download the artifact
   `taskmonium-<version>` from the run page.
3. Upload that AAB by hand to the internal track in Play Console (Play App Signing on, upload key as above).
4. From the next tag on, CI uploads by itself.

## Signing
- **Play App Signing**: Google holds the app-signing key, and we keep only an **upload key** (resettable if lost).
- Locally: `keystore.properties` (gitignored, template `keystore.properties.example`).
- CI: GitHub Environment `production` secrets:
  `UPLOAD_KEYSTORE_BASE64`, `UPLOAD_KEYSTORE_PASSWORD`, `UPLOAD_KEY_ALIAS`, `UPLOAD_KEY_PASSWORD`,
  `PLAY_SERVICE_ACCOUNT_JSON`.
- Generate: `keytool -genkeypair -v -keystore upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 9125`
  then `[Convert]::ToBase64String([IO.File]::ReadAllBytes("upload.jks"))` → secret. Keep an offline backup.

## Getting the app on the Pixel 9
1. **Sideload (M1–M3, simplest):** enable Developer options → USB debugging (or Wireless debugging), then
   `./gradlew installDebug` (or `installRelease` with a signing config). Updates overwrite in place, and data is kept.
2. **Play internal track (M5, REL-01..05):** up to 100 testers, available within minutes, auto-updates.
   `PACKAGE_USAGE_STATS` needs **no** Permissions declaration form (not in Play's sensitive-permissions list, checked
   2026-12-01), but the listing and the onboarding disclosure must show usage tracking as the core purpose. Play does
   require the **Health apps declaration** for the Health Connect permissions, a **Data safety** form and a
   **privacy policy URL** (review PROD-03/04/06/07). Verify the effective merged manifest, backup/transfer configuration and signed recovery path for REL-05/07/08.

## Dependabot
Weekly Gradle PRs (grouped: Kotlin toolchain, Compose, AndroidX), monthly Actions and Bundler.
Toolchain bumps (AGP / Gradle / Kotlin) must be checked together; see the header of `libs.versions.toml`.

## Readiness evidence

INFRA-04 records repository visibility, required PR checks and an actual hosted CI result. INFRA-06 verifies that the managed-device workflow runs the active app and database suites, including skip reporting. INFRA-14 adds schema and supported migration checks when the first migration lands. Use disposable installs for connected instrumentation and restore testing. See [TESTING.md](TESTING.md).
