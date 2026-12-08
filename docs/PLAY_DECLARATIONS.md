# Play Console declarations

Drafted answers for the Play Console "App content" forms, with the evidence behind each answer, so they can be
filled in (and re-checked) without re-deriving them. Source findings: PROD-03, PROD-06, PROD-07 and PROD-12 in
[review/03-production-readiness.md](review/03-production-readiness.md). Status: **draft 2026-12-08 (REL-05 release manifest verified), not submitted**.
Re-read the Play Help pages linked there on the day of submission; forms change.

## When to re-check this file

- Any change to [app/permissions-allowlist.txt](../app/permissions-allowlist.txt) (`:app:verifyReleasePermissions`
  fails on a new permission, so a change there is always deliberate).
- Any feature that sends data off the phone (crash reporting, sync, ads, analytics): the Data safety answer changes
  from "no data collected" to "collected" and Play reviews it again.
- Any new Health Connect data type (FIT-17) or a change to background or history reads.
- Any change to what Android backup includes (`app/src/main/res/xml/data_extraction_rules.xml`).

## Evidence (verified 2026-12-08 on merged release manifest)

| Fact | Where |
|---|---|
| No `INTERNET` permission; release manifest permissions are limited to the 11 entries in the allowlist (`:app:verifyReleasePermissions` passes: `11 requested, all allowed`) | `app/permissions-allowlist.txt`, `:app:verifyReleasePermissions`, merged release manifest |
| `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE` come from WorkManager/AndroidX (constraint checks/scheduling); nothing is sent | allowlist comment, merged release manifest |
| Usage history, goals, categories, personal entries, and fitness data are stored only in `taskmonium.db` on the phone (`health_sensitive.db` schema exists but cycle/sexual-activity permissions are debug-only per HCD-14) | `docs/ARCHITECTURE.md`, `DatabaseModule.kt` |
| Android backup and device transfer include `taskmonium.db` (excluding `health_sensitive.db*`) and `datastore/user_prefs.preferences_pb` only; `noBackupFilesDir/db-copies`, `export-device-id`, and internal bookkeeping DataStores/prefs stay local | `data_extraction_rules.xml`, `backup_rules.xml`, `AndroidManifest.xml` (`allowBackup="true"`) |
| Backups and exports made in Settings › Data & backup (one-off `.db`/`.zip` or weekly) are written via Android's system file/folder picker (SAF) to a place the user chose; the app has no network | `DatabaseBackupRepository`, `AutoBackupRepository`, `ExportRepository` |
| Health Connect is read only in release: `READ_STEPS`, `READ_EXERCISE`, `READ_HEALTH_DATA_HISTORY`, `READ_HEALTH_DATA_IN_BACKGROUND` only (HCD-14) | `core/healthconnect/src/main/AndroidManifest.xml` |
| Open-source licenses are bundled at build time; no network at runtime | AboutLibraries plugin on `:app` (PROD-10) |

### Merged release manifest audit (`app/build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml`)

- **`<uses-permission>` (11; 0 `<uses-permission-sdk-23>`):** `POST_NOTIFICATIONS`, `PACKAGE_USAGE_STATS`, `health.READ_STEPS`, `health.READ_EXERCISE`, `health.READ_HEALTH_DATA_HISTORY`, `health.READ_HEALTH_DATA_IN_BACKGROUND`, `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`, `com.vkoukoutsas.taskmonium.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (with signature-level `<permission>`).
- **`<queries>`:** `MAIN/LAUNCHER` intent, `MAIN/HOME` intent, and package `com.google.android.apps.healthdata`.
- **Backup attributes:** `allowBackup="true"`, `dataExtractionRules="@xml/data_extraction_rules"` (API 31+, active for `minSdk 31`), `fullBackupContent="@xml/backup_rules"`.
- **Exported components (`exported="true"`):**
  - Activities / aliases: `MainActivity` (`MAIN/LAUNCHER`), `HealthPermissionsRationaleActivity` (`androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE`), `ViewPermissionUsageActivity` alias (`VIEW_PERMISSION_USAGE` / `HEALTH_PERMISSIONS`, guarded by `android.permission.START_VIEW_PERMISSION_USAGE`).
  - Services: `GoalTileService` (`QS_TILE`, guarded by `android.permission.BIND_QUICK_SETTINGS_TILE`), `SystemJobService` (WorkManager, guarded by `android.permission.BIND_JOB_SERVICE`), `HealthDataSdkService` (`ACTION_BIND_SDK_SERVICE`, Health Connect SDK). `SystemForegroundService` and `MultiInstanceInvalidationService` are `exported="false"`.
  - Receivers: `DiagnosticsReceiver` and `ProfileInstallReceiver` (both guarded by `android.permission.DUMP`). `GoalLogReceiver`, `ForceStopRunnable$BroadcastReceiver`, and `RescheduleReceiver` (`enabled="false"`) are `exported="false"`.
  - Providers: none exported (`androidx.startup.InitializationProvider` is `exported="false"`).

## Data safety (PROD-07)

| Question | Answer | Why |
|---|---|---|
| Does your app collect or share any of the required user data types? | **No** | Play counts data as collected only when it leaves the device. Taskmonium processes usage and fitness data on the phone and has no internet permission. |
| Is all of the user data collected by your app encrypted in transit? | Not applicable | Nothing is transmitted by the app. |
| Do you provide a way for users to request that their data is deleted? | Explain in the privacy policy | Settings › Data & backup › Delete all data wipes all app databases, DataStores, kept copies, diagnostics, and scheduled work in-app (REV-16), and Settings › Fitness › Delete fitness data removes imported health data (PROD-12 B). Uninstalling or clearing app storage also deletes everything. |
| Privacy policy URL | `https://vkoukoutsas.github.io/taskmonium/privacy.html` (PROD-04 A; publish `site/` first) | The same URL is linked from Settings › Privacy & about, onboarding and the Health Connect rationale screen (`AppLinks.PRIVACY_POLICY`). |

Points to state in the privacy policy, not in the form:

- Android backup to the user's own Google account and device-to-device transfer are run by Android, not by the
  developer; they are end-to-end encrypted when the phone has a screen lock (PROD-05 A).
- Backup files the user saves from Data & backup go where the user chooses. If that folder belongs to a cloud drive
  app, that app uploads it under its own terms; Taskmonium never sends it.

## Health apps declaration (PROD-03)

Feature to select: *Health and fitness → Activity and fitness*. One justification per data type. **Owner decision
2026-12-06: option A, all four permissions** (PROD-03); dropping history (option B) is the fallback if review refuses.

| Permission | Justification draft |
|---|---|
| `READ_STEPS` | Shows the user's daily, weekly, monthly and yearly steps in the Fitness tab and evaluates step goals the user creates (for example 8,000 steps a day). |
| `READ_EXERCISE` | Lists walks, hikes and bike rides in the Fitness tab with their time and steps, and evaluates activity goals the user creates (for example 30 minutes of walking a day, 3 rides a week). |
| `READ_HEALTH_DATA_HISTORY` | Imports the user's history once after connecting, so the Fitness tab's year view and the "change versus last period" comparisons include data from before the app was installed. |
| `READ_HEALTH_DATA_IN_BACKGROUND` | A periodic catch-up (every 6 hours while the device is idle and battery is not low) while the app is closed, so a step or activity goal reminder reflects what the user's watch uploaded later in the day, and goals are up to date when the user opens the app. |

All four: data is shown to the user only, processed on the phone, never sold, shared or used for advertising.

## Sensitive permissions (PROD-06)

- `PACKAGE_USAGE_STATS` (Usage access) is not on Play's declaration-form list as of 2026-12-01. Disclosure happens
  in onboarding before Android's settings open. On the first upload, check App content → "Sensitive app
  permissions" in case Play asks anyway.
- `POST_NOTIFICATIONS`: runtime permission, no form.
- No exact alarm, full-screen intent, accessibility service or `QUERY_ALL_PACKAGES` (`<queries>` for `MAIN/LAUNCHER` and `MAIN/HOME` intents and `com.google.android.apps.healthdata` instead). `FOREGROUND_SERVICE` is merged from WorkManager; the app never starts a foreground worker (`SystemForegroundService` is `exported="false"`), so no foreground service type is declared.

## Other forms

| Form | Answer draft | Owner decision |
|---|---|---|
| Ads | No ads | Changes if monetization adds ads (review file 05) |
| Target audience | 18+ or 13+; not designed for children | Owner picks the age group |
| Content rating | Questionnaire: no violence, user content, gambling or location sharing | — |
| Health disclaimer | "Not a medical device", shown in Settings › Privacy & about, the privacy policy and the listing | — |
| Contact email | Dedicated address (PROD-11 A); placeholder `vkoukoutsas@placeholder.com` in the app and `site/` until it exists | Create the address, then replace it in `AppLinks.FEEDBACK_EMAIL` and `site/` |
