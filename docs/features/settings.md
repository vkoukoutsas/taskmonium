# Feature: Settings

- **Module:** `feature:settings`
- **Backlog epic:** SET
- **Status:** in progress (basics done, M1)

## Goal
See whether tracking works, and adjust appearance.

## Screens & states
| Section | Items | Status |
|---------|-------|--------|
| Tracking | Usage access status + last update time → system settings; **Hidden apps** (SET-04, implemented): row with the count → screen grouped Hidden by you / Hidden by default / Shown by you, Show and Hide again with snackbar Undo; history is kept, so showing restores it; **Not tracked apps** with "Track again" (DNT-06, [do-not-track.md](do-not-track.md)); week numbering ISO / locale (RANGE-09, done: "Weeks" segmented control) | ✅ / 🚧 |
| Health Connect (FIT-11, implemented) | Status; data read per type → "Manage in Health Connect"; past data and background toggles; history import progress and Re-import; last sync and Retry; Show fitness; Disconnect (imported data is always kept). See [fitness.md](fitness.md#settings--health-connect-fit-11) | ✅ (device check pending) |
| Appearance | Theme (System/Light/Dark), Dynamic color | ✅ |
| Privacy | "Usage is processed on this phone": no account, server or internet permission; Android may back up or transfer usage history and settings per the device's backup settings (SET-03a, matches `data_extraction_rules.xml`) | ✅ |
| About | Settings › Privacy & about: version, health note, open-source licenses (AboutLibraries); privacy-policy link (SET-03, PROD-04) | ✅ / 🚧 |
| Layout | UX-19 A: top level is one row per area with its state; Tracking, Notifications (Android channels), Fitness & Health Connect, Appearance and Privacy & about are subpages | ✅ |
| Data | "Data & backup": Back up now, Back up every week (folder, newest 4 kept), Restore, copies kept on this phone (D-2). Open export format, mirror folder, devices later (DATA-14, see [portability.md](portability.md)) | ✅ / 🚧 M4 |
| Later | Day starts at (SET-05), retention (DATA-02) | 🚧 |

## Data
`UserDataRepository` (DataStore `user_prefs`), `UsageRepository.hasUsageAccess()` / `lastRefreshedAt`.

## Test plan
SET-02 (implemented): `AppVersionProvider` replaces the Context lookup; `SettingsViewModelTest` covers initial state, version, last refresh, access on resume, theme, dynamic color, week policy and the hidden count. `HiddenAppsViewModelTest` covers grouping, Show for user- and default-hidden apps, Hide again and Undo. Manual: on the reference phone, find Key Chain under Hidden by default, show it, check Today counts it, then Hide again.

## Next delivery

- SET-02 enables the ignored tests with a fake version provider. Verify initial preferences, access, last successful refresh, theme and week policy.
- SET-03a brings the privacy correction forward. Suggested copy: “Taskmonium processes usage on your device. Android may back up or transfer usage history and preferences according to your device settings.” Licenses and the full privacy policy remain in SET-03 for release preparation.
- SET-04 adds Hidden apps with immediate undo/unhide and clear handling for apps hidden by default. Verify Key Chain as a system-package example. Keep reduced-detail and exclude-all controls in Not tracked apps once DNT ships.
- SET-05 remains a product decision until day cutoff behavior is specified across ranges, goals, DNT and archives.
