# Play Console declarations

Drafted answers for the Play Console "App content" forms, with the evidence behind each answer, so they can be
filled in (and re-checked) without re-deriving them. Source findings: PROD-03, PROD-06, PROD-07 and PROD-12 in
[review/03-production-readiness.md](review/03-production-readiness.md). Status: **draft 2026-12-06, not submitted**.
Re-read the Play Help pages linked there on the day of submission; forms change.

## When to re-check this file

- Any change to [app/permissions-allowlist.txt](../app/permissions-allowlist.txt) (`:app:verifyReleasePermissions`
  fails on a new permission, so a change there is always deliberate).
- Any feature that sends data off the phone (crash reporting, sync, ads, analytics): the Data safety answer changes
  from "no data collected" to "collected" and Play reviews it again.
- Any new Health Connect data type (FIT-17) or a change to background or history reads.
- Any change to what Android backup includes (`app/src/main/res/xml/data_extraction_rules.xml`).

## Evidence (as of 2026-12-06)

| Fact | Where |
|---|---|
| No `INTERNET` permission; release manifest permissions are limited to the allowlist | `app/permissions-allowlist.txt`, `:app:verifyReleasePermissions` (CI and release) |
| `ACCESS_NETWORK_STATE` comes from WorkManager (constraint checks); nothing is sent | allowlist comment, merged manifest |
| Usage history, goals, categories, fitness data are stored only in the app's Room database on the phone | `docs/ARCHITECTURE.md` |
| Android backup and device transfer include the database and the user settings file only | `data_extraction_rules.xml` |
| Backups made in Settings › Data & backup (one-off or weekly) are written by the system file picker to a place the user chose; the app has no network | `DatabaseBackupRepository`, `AutoBackupRepository` |
| Health Connect is read only (no write permissions) | `core/healthconnect/src/main/AndroidManifest.xml` |
| Open-source licenses are bundled at build time; no network at runtime | AboutLibraries plugin on `:app` (PROD-10) |

## Data safety (PROD-07)

| Question | Answer | Why |
|---|---|---|
| Does your app collect or share any of the required user data types? | **No** | Play counts data as collected only when it leaves the device. Taskmonium processes usage and fitness data on the phone and has no internet permission. |
| Is all of the user data collected by your app encrypted in transit? | Not applicable | Nothing is transmitted by the app. |
| Do you provide a way for users to request that their data is deleted? | Explain in the privacy policy | Uninstalling or clearing the app's storage deletes everything; Settings › Fitness › Delete fitness data removes imported health data (PROD-12 B). "Delete all data" in-app is still planned (D-3). |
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
| `READ_HEALTH_DATA_IN_BACKGROUND` | An hourly catch-up while the app is closed, so a step or activity goal reminder reflects what the user's watch uploaded later in the day, and goals are up to date when the user opens the app. |

All four: data is shown to the user only, processed on the phone, never sold, shared or used for advertising.

## Sensitive permissions (PROD-06)

- `PACKAGE_USAGE_STATS` (Usage access) is not on Play's declaration-form list as of 2026-12-01. Disclosure happens
  in onboarding before Android's settings open. On the first upload, check App content → "Sensitive app
  permissions" in case Play asks anyway.
- `POST_NOTIFICATIONS`: runtime permission, no form.
- No exact alarm, full-screen intent, accessibility service or `QUERY_ALL_PACKAGES` (`<queries>` for launcher apps
  and Health Connect instead). `FOREGROUND_SERVICE` is merged from WorkManager; the app never starts a foreground
  worker, so no foreground service type is declared.

## Other forms

| Form | Answer draft | Owner decision |
|---|---|---|
| Ads | No ads | Changes if monetization adds ads (review file 05) |
| Target audience | 18+ or 13+; not designed for children | Owner picks the age group |
| Content rating | Questionnaire: no violence, user content, gambling or location sharing | — |
| Health disclaimer | "Not a medical device", shown in Settings › Privacy & about, the privacy policy and the listing | — |
| Contact email | Dedicated address (PROD-11 A); placeholder `vkoukoutsas@placeholder.com` in the app and `site/` until it exists | Create the address, then replace it in `AppLinks.FEEDBACK_EMAIL` and `site/` |
