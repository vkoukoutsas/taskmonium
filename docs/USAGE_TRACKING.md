# How Android lets an app track app usage (and what Taskmonium uses)

This is the most important design document of the project: everything the app can ever show depends on what the OS
exposes. Read it before touching `core:usagestats`, `core:data/ingest` or anything in the GOAL epic.

Target: **Android 17 (API 37)**, reference device **Pixel 9**, minSdk 31 (ADR-0011).

---

## 1. The options at a glance

| # | Mechanism | What you get | Permission / user action | Real-time? | Google Play | Used in Taskmonium |
|---|-----------|--------------|--------------------------|------------|-------------|--------------------|
| A | **`UsageStatsManager.queryEvents()`** (raw event log) | Every activity RESUMED/PAUSED/STOPPED per package + screen on/off, keyguard, shutdown, with ms timestamps | `PACKAGE_USAGE_STATS` = **"Usage access"** special access, granted by the user in Settings | No (pull, seconds after the fact) | ✅ Allowed for usage-tracking apps | ✅ **Primary source** (M1) |
| B | `UsageStatsManager.queryUsageStats()` / `queryAndAggregateUsageStats()` (aggregated buckets) | Per package per daily/weekly/monthly/yearly bucket: `totalTimeInForeground`, `totalTimeVisible` (API 29+), `lastTimeUsed` | Same "Usage access" | No | ✅ | ⏳ Backfill of days older than the raw log, cross-check (TRK-07) |
| C | `UsageStatsManager.queryEventStats()` (API 28+) | Counts/durations of device-level events: screen interactive time, keyguard shown/hidden (≈ unlocks) | Same | No | ✅ | ⏳ Unlocks / pickups (TRK-06) |
| D | `UsageStatsManager.queryEvents(UsageEventsQuery)` (API 35+) | Same as A, but filtered server-side by event type (less IPC) | Same | No | ✅ | ⏳ Optimisation (TRK-08) |
| E | `ApplicationInfo.category` (API 26+) | The category the developer declared (`GAME`, `SOCIAL`, `VIDEO`, `AUDIO`, `NEWS`, `MAPS`, `PRODUCTIVITY`, `IMAGE`, `ACCESSIBILITY`) | None (package visibility via `<queries>`) | n/a | ✅ | ✅ Stored now, seeds default categories (CAT-02) |
| F | `registerAppUsageObserver` / `registerAppUsageLimitObserver` / `registerUsageSessionObserver` | Callbacks when an app hits a time limit: exactly what Digital Wellbeing's "App timers" use | `OBSERVE_APP_USAGE`: **signature/privileged only** (`@SystemApi`) | Yes | ❌ Not available to Play apps | ❌ Impossible |
| G | **Digital Wellbeing** app data | Google's own screen-time numbers | No public API, content provider or intent contract | n/a | n/a | ❌ Only used as a manual cross-check |
| H | **AccessibilityService** (`TYPE_WINDOW_STATE_CHANGED`) | Instant notification of every foreground app change | User enables the service in Accessibility settings; on Android 13+ sideloaded apps hit "Restricted setting" first | ✅ Yes | ⚠️ Policy requires accessibility use or prominent disclosure + declaration form; frequent rejections for "blocker" apps | ❌ Rejected for now (ADR-0009). Only option for instant blocking. |
| I | **Foreground service + polling A** every N seconds | Near-real-time "what's in front now" | `FOREGROUND_SERVICE` + type (`specialUse` on Android 14+, needs Play justification), permanent notification | ~Yes (N s) | ⚠️ Must justify `specialUse` | ⏳ Option for GOAL-07 (limit enforcement), only while a limited app is open |
| J | `SYSTEM_ALERT_WINDOW` ("Display over other apps") | Draw a "time's up" screen over another app; also exempts the app from background-activity-start limits | Special access granted in Settings | n/a | ✅ With a clear use case | ⏳ GOAL-07 |
| K | Notifications (`POST_NOTIFICATIONS`, runtime permission since Android 13) | Warn at 80 % / 100 % of a limit | Runtime dialog | n/a | ✅ | ⏳ GOAL-06 |
| L | `DevicePolicyManager` (device/profile owner), `setPackagesSuspended` | Really suspend an app (greyed icon, can't open) | Device-owner provisioning = factory reset or `adb dpm set-device-owner`; incompatible with a normal personal phone setup | n/a | Only for real DPC/MDM apps | ❌ |
| M | `ActivityManager.getRunningTasks()` / `getRunningAppProcesses()` | Used to show the foreground app | — | — | — | ❌ Since Android 5 it only returns your own app |
| N | `adb shell dumpsys usagestats` | Full human-readable dump of the OS database | USB debugging | — | — | 🛠 Debugging only (§8) |

**Bottom line**

- **Tracking (what Taskmonium does now):** Usage access + the raw event log (A), copied into our own Room database,
  because the OS only keeps the raw log for a few days. Aggregated buckets (B) are a fallback, not the source of truth:
  they are attributed to buckets in a way that is imprecise at day boundaries.
- **Categories:** our own data model, seeded from `ApplicationInfo.category` (E). No OS API groups apps for you.
- **Goals (soft):** pure computation on our own data (`EvaluateUsageRulesUseCase`, already implemented).
- **Limits (hard):** the OS gives third-party apps **no** limit callback (F is system-only). Options, from least to
  most invasive: periodic check + notification (K), "predicted hit time" scheduling (§6), foreground polling (I) +
  overlay (J), accessibility service (H). See ADR-0009.

---

## 2. Usage access ("PACKAGE_USAGE_STATS")

- Declared in `core/usagestats/src/main/AndroidManifest.xml` with `tools:ignore="ProtectedPermissions"`.
  Declaring it does **nothing** by itself. It is an *app-op*: the user flips a switch in
  **Settings → Apps → Special app access → Usage access → Taskmonium**.
- We open that screen with `Settings.ACTION_USAGE_ACCESS_SETTINGS` plus a `package:` URI, which on Pixels jumps straight to
  our toggle (`OnboardingScreen.openUsageAccessSettings()`).
- There's **no callback** when it is granted or revoked. We re-check on every screen resume with
  `AppOpsManager.unsafeCheckOpNoThrow(OPSTR_GET_USAGE_STATS, uid, pkg)` (`AppOpsUsageAccessChecker`).
- Without access, `queryEvents()` returns an empty log (no exception). The ingester checks access first and never
  treats "empty" as "nothing happened" (it won't wipe stored days, §5).
- Testing shortcut (also what `AppNavigationTest` does):
  `adb shell appops set com.vkoukoutsas.taskmonium.debug GET_USAGE_STATS allow`

## 3. Package visibility (labels and icons)

Since Android 11, apps can only see other packages they declare an interest in. `QUERY_ALL_PACKAGES` is
**restricted on Google Play**, so we declare `<queries>` for `MAIN/LAUNCHER` and `MAIN/HOME` intents instead. That makes
every app with a launcher icon visible (label, icon, category) plus the home-screen launcher(s).

Packages in the usage log that are **not** visible (permission dialogs, installers, other system components) are
stored with their package name as label and **hidden by default** (`excluded_by_default`). Launchers and System UI are
hidden too: Digital Wellbeing does the same. The user can override per app (SET-04).

## 4. Sessionization: from raw events to "time in app"

Implemented in `core/data/.../ingest/UsageSessionizer.kt`, tested in `UsageSessionizerTest`.

1. A package is **in the foreground while at least one of its activities is RESUMED**. It leaves when its last
   resumed activity is PAUSED (STOPPED counts too, if a PAUSED was missed).
2. **Screen off, keyguard shown, shutdown and startup close every open session.** An activity can stay "resumed"
   behind a dark or locked screen, and that isn't usage.
3. A PAUSE or STOP for a package not yet seen in the query window means it was **already in front at the window
   start**, so its session starts at the window start (and ends no later than the first screen-off).
4. Sessions still open at "now" are closed at "now" (they are recomputed on the next run).
5. Same-package sessions separated by ≤ 2 s are **merged** (switching activities inside one app), except across a
   **device-close boundary** (screen off, keyguard shown, shutdown, startup): a pause shortly before the lock and a
   resume shortly after the unlock stay two sessions (TRK-11).
6. Sessions are **split at local midnight**, so every session belongs to exactly one day.

**Overlap accounting (TRK-11).** Time is counted per package, never per screen. Two resumed activities of the *same*
package are one session. Two *different* packages resumed together (split screen, multi-window) each get their own
full session, so the sum over apps can exceed wall-clock time; the day total is the sum over apps, as in Digital
Wellbeing. A resume with no matching pause (stale resume) ends at the first screen-off, keyguard, shutdown or startup
after it, or at the end of the query window when there is none. A late pause for an app already closed is ignored.
Quick app switching keeps each app's own time: A, a short B and A again within 2 s merges A and still counts B.

Covered by `UsageSessionizerTest` and `UsageIngestorTest` (device-close merges, PiP, time-zone travel, stale resumes,
split screen, rapid switching). The on-phone comparison against Digital Wellbeing is TRK-09.

Known limitations:

- **Split screen / multi-window:** two apps can be RESUMED at the same time, and both get counted. This is usually
  what you want.
- **Picture-in-picture video** pauses the activity, so PiP time is **not** counted (Digital Wellbeing may count it).
- **Work profile / Private space** (Android 15+) apps run as another user: their usage isn't visible from the
  personal profile.
- **Time zone changes:** days follow the zone at ingestion time. Travelling across zones can move a session to a
  neighbouring day.

## 5. Ingestion: copying the OS log into Room

Implemented in `UsageIngestor` (tested policy: `UsageIngestorPolicyTest`).

```
queryFrom = startOf(day of last successful run)   (first run: today - 9 days)
events    = queryEvents(queryFrom, now)
if events is empty -> stop (never wipe)
trusted   = checkpoint exists AND its day is <= 3 days ago
sessionizeFrom = trusted ? queryFrom : max(queryFrom, first event)      -- TRK-14
replaceFrom    = max(sessionizeFrom,
                     protectedUntil,                                     -- floor left by an untrusted run
                     no checkpoint ? latest stored session end : -inf)   -- restored rows of unknown provenance
               (never later than now)
sessions = sessionize(events, sessionizeFrom..now), clipped to start >= replaceFrom
untracked = sessions of packages in untracked_apps        -- planned DNT-02: reduced in memory to
sessions  = sessions - untracked                          --   per-app daily totals; no sessions written
refresh app metadata for packages seen
DELETE sessions starting >= replaceFrom; trim sessions spanning it; INSERT sessions   -- one transaction
checkpoint = now; if untrusted: protectedUntil = max(protectedUntil, replaceFrom)    -- one DataStore edit
```

- **Idempotent:** re-running it gives the same rows. A worker and the UI racing is harmless (there's also a mutex).
- **Midnight-safe:** recomputing from the *start of the last run's day* fixes sessions that were still open at the
  last run or crossed midnight.
- **History-safe (TRK-14):** stored time before `replaceFrom` is never deleted. The OS log is only trusted back to the
  query start with a recent checkpoint; otherwise coverage starts at the first event the OS returned, so a log whose
  first event is a PAUSE can't produce a session reaching back days. The checkpoint and `protectedUntil` live in the
  `ingestion` DataStore, which is excluded from backup/transfer: after an OS restore the restored rows win over the
  new phone's log for the time they cover, and the new phone only fills in after them, also on later refreshes.
  Losing the checkpoint after a session write behaves the same way (no double count; an open session can end up as
  two rows split at the old end). Write order: metadata, sessions, then checkpoint.
- **Retention (DATA-02):** the only deletion of old usage is the user's "Keep history" choice (forever by default; 1 year or 90 days). After each hourly run, under the ingestion lock and after goal history is stored, rows of days before the kept window are removed: sessions of every device, kept "Other" totals and unlocks. Goals, goal history, achievements and fitness data stay.
- **When it runs:** whenever Today, Onboarding or a refresh needs it, plus hourly via WorkManager
  (`UsageIngestionWorker`), so the OS log is always copied long before the OS purges it.

### Retention

The OS keeps the **raw event log only for a limited time**. On current Android versions that's about a week in
practice, but it's not part of any public API contract and can vary by device. Aggregated buckets live longer
(AOSP keeps roughly 7 days of daily, 4 weeks of weekly, 6 months of monthly and 2 years of yearly buckets), but they
are coarse. Consequences:

- **History older than a few days exists only in our database.** Hence: no destructive migrations (ADR-0004), Auto
  Backup includes the DB; since D-2 (2026-12-01) Settings › Data & backup also writes a full copy to a file the
  user picks and restores it. The open export format, a mirror folder and import with merge come in M4
  (DATA epic, [features/portability.md](features/portability.md)).
- Nothing is deleted by age (D-6: no retention limit). An ingestion run that finds nothing new writes nothing (ARCH-06).
- If the app wasn't run for longer than `SAFE_RECOMPUTE_DAYS` (3), the ingester only rewrites from the first event
  the OS still returns, because the start of the last-run day may already be gone from the OS.
- First run backfills whatever the OS still has (up to 9 days). TRK-07 (approximate older days from daily buckets) is
  deferred: daily buckets don't outlive the raw log (A-TRK-07).

## 6. Goals and limits: how enforcement can work without system APIs

Evaluating progress is easy: `EvaluateUsageRulesUseCase` compares today's usage with each rule
(80 % = WARNING, 100 % = EXCEEDED for limits; REACHED for minimum goals). The hard part is reacting *while* the user
is in the app. In increasing order of power, cost and policy risk:

1. **Passive (GOAL-04/05):** progress shown in the app. No permissions.
2. **Periodic check + notification (GOAL-06):** WorkManager every 15 min (its minimum period) ingests, evaluates and
   posts a notification at 80 % / 100 %. Needs `POST_NOTIFICATIONS`. Detection lag is up to about 15 min.
3. **Predicted hit time (GOAL-06b):** after each ingestion, if a limited app is currently in front (an open session at
   "now"), schedule a one-time work at `now + remaining`. When it fires: ingest, evaluate, notify. The lag drops to
   seconds or minutes with no constant polling. It can't react to an app being *opened* (no event reaches us), so it
   combines with (2). Implemented: `PredictLimitHitUseCase` and `RuleCheckWorker` (A-GOAL-06b).
4. **Foreground watcher (GOAL-07, optional):** a short-lived foreground service (`specialUse`) polling
   `queryEvents` every ~5 s *only while a limited app is open*. When the limit is exceeded, show a full-screen
   "time's up" overlay (`SYSTEM_ALERT_WINDOW`) with "close app" (go to the home screen) / "5 more minutes".
5. **Accessibility service:** instant and reliable, but Play-policy-sensitive and privacy-heavy. Not planned.

ADR-0009 records the choice: 1 → 2 → 3 in M3, 4 decided later after living with notifications.

## 7. Accuracy vs Digital Wellbeing

Both read the same OS database, but Digital Wellbeing uses its own (private) rules. Expect small differences:

- PiP and some overlay or bubble windows (DW may count them, we don't).
- Very short app switches (our 2 s merge vs DW's rules).
- Launcher and System UI (both hide them).

Manual check TRK-09: for 7 days, compare the totals and top 5 apps with Settings → Digital Wellbeing. A difference
of up to about 5 % is expected; anything bigger becomes a `UsageSessionizerTest` case built from the real event dump.

## 8. Debugging on the Pixel 9

```powershell
adb shell appops get com.vkoukoutsas.taskmonium.debug GET_USAGE_STATS    # is access granted?
adb shell appops set com.vkoukoutsas.taskmonium.debug GET_USAGE_STATS allow
adb shell dumpsys usagestats > usagestats.txt                            # the OS view: events + buckets
adb shell dumpsys usagestats | Select-String "com.instagram.android"     # one app
adb shell dumpsys jobscheduler | Select-String taskmonium                # is the WorkManager job scheduled?
```

In Android Studio: **App Inspection → Database Inspector** shows `usage_sessions` and `apps` live;
**Background Task Inspector** shows the `usage-ingestion-periodic` work.

## Reliability follow-ups

TRK-11 (done, see §4) verified overlap, lock/merge boundaries and stale resumes with replay tests; cached labels after uninstall are REV-01. TRK-13 distinguishes permission changes and failed refreshes. TRK-14's coverage-aware replacement is implemented as described in §5, with JVM restore and partial-input tests; device restore evidence comes from DATA-03. RANGE-11 reconciles report date ownership without rewriting recorded dates. See the [test plan](TESTING.md).
