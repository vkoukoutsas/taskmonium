# Feature: Onboarding

- **Module:** `feature:onboarding`
- **Backlog epic:** ONB
- **Status:** in progress (code complete, M1)

## Goal
Get the one permission the app needs ("Usage access") with a clear reason and a privacy promise, in as few taps as
possible.

## User stories
ONB-01, ONB-02.

## Screens & states
| Screen | States | Notes |
|--------|--------|-------|
| Onboarding | access off / access granted (auto-continues) | Button opens our toggle directly (`ACTION_USAGE_ACCESS_SETTINGS` + `package:` URI) |
| Health Connect (FIT-10, implemented, first run only) | optional page after usage access: Connect / Not now | Opens the Health Connect permission dialog; "Not now" leaves the Fitness tab not connected. See [fitness.md](fitness.md#onboarding-fit-10) |

## Data
Sets `UserPreferences.hasCompletedOnboarding` and leaves. It doesn't wait for ingestion (TRK-13): Today ingests on
resume (backfill of up to 9 days) and shows a failure with Retry. Done is sent once per ViewModel.

## Navigation
- Entry: start destination when onboarding isn't completed **or** access is off; from Today's NoUsageAccess state.
- Exit: `onDone` → back to Today (if it came from there) or replaces itself with Today.

## Permissions / platform APIs
`PACKAGE_USAGE_STATS` (app-op). There's no grant callback: `LifecycleResumeEffect` → `OnboardingViewModel.onResume()`.

## Edge cases & errors
- The user grants access, then revokes it later: Today shows NoUsageAccess; Settings shows "Off".
- OEMs without the per-app deep link: falls back to the full Usage access list.

## Test plan
`OnboardingViewModelTest` (no access → nothing; access on return → onboarding completed, ingestion, Done effect).

## Open questions
- Show a short animation or screenshot of the toggle? (DES)

## Follow-up acceptance (TRK-13 and SET-03a)

Treat denial, revoked access, an empty read and an ingestion error as distinct. After grant, an ingestion failure must remain recoverable with retry and an explicit status. Verify that retries cannot emit duplicate navigation and that subsequent cold starts remain usable. Explain on-device processing and Android-managed cloud backup/device transfer in the permission rationale (SET-03a: copy updated, on-device check pending). See [Settings](settings.md).
