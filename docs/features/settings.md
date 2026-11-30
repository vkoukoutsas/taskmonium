# Feature: Settings

- **Module:** `feature:settings`
- **Backlog epic:** SET
- **Status:** in progress (basics done, M1)

## Goal
See whether tracking works, and adjust appearance.

## Screens & states
| Section | Items | Status |
|---------|-------|--------|
| Tracking | Usage access status + last update time → system settings; Hidden apps (SET-04); **Not tracked apps** with "Track again" (DNT-06, [do-not-track.md](do-not-track.md)); week numbering ISO / locale (RANGE-09, done: "Weeks" segmented control) | ✅ / 🚧 |
| Appearance | Theme (System/Light/Dark), Dynamic color | ✅ |
| Privacy | "Your data stays on this phone" | ✅ |
| About | Version; licenses + privacy policy (SET-03) | ✅ / 🚧 |
| Data | "Data & backup" → `feature:portability`: export, mirror folder, weekly backups, import, devices (DATA-14, see [portability.md](portability.md)). Replaces the "Export comes later" row | 🚧 M4 |
| Later | Day starts at (SET-05), retention (DATA-02) | 🚧 |

## Data
`UserDataRepository` (DataStore `user_prefs`), `UsageRepository.hasUsageAccess()` / `lastRefreshedAt`.

## Test plan
SET-02: move the versionName lookup behind an interface, then ViewModel tests with fakes.
