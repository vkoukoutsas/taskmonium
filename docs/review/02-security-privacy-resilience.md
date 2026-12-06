# 02 — Security, privacy, resilience and data safety

- **Reviewed at:** commit `3b77a8c` (2026-12-01). Review only; no code changed, no instrumentation run.
- **Progress:** done (SEC-01..09, RES-01..08; manifests, backup rules, receiver/PendingIntents, erasure, encryption,
  export design, CI/supply chain, workers, ingestion, DataStore, Room corruption/migrations, crash visibility,
  retention, clock/zone). Not verified on device (TRK-09 freeze); merged manifest on disk is stale (2026-11-30).

IDs: `SEC-nn` security/privacy, `RES-nn` resilience/data safety. Format per [README](README.md).

## What is already in good shape (no action)

- **No INTERNET permission, no analytics/crash SDK, no logging calls in `src/main`** (grep for `Log.*`, `Timber`,
  `println`, `printStackTrace` finds only the INFRA-11 TODO in `TaskmoniumApplication.kt:31`). Nothing sensitive can
  leak through logcat today.
- **Exported surface is minimal:** `MainActivity` (launcher), `HealthPermissionsRationaleActivity` + the
  `VIEW_PERMISSION_USAGE` alias (required by Health Connect; the alias is guarded by
  `START_VIEW_PERMISSION_USAGE`), WorkManager/startup provider `exported="false"`, `GoalLogReceiver`
  `exported="false"` (`core/work/src/main/AndroidManifest.xml:8-10`).
- **PendingIntents are explicit and `FLAG_IMMUTABLE`** (`RuleNotifier.kt:114-119`, `:126-131`). `MainActivity` parses
  its only extra defensively (`MainActivity.kt:73-75`, `entries.firstOrNull`, no `valueOf` crash).
- **No `QUERY_ALL_PACKAGES`**; `<queries>` limited to LAUNCHER/HOME (`core/usagestats/.../AndroidManifest.xml:23-32`).
  Health Connect permissions are read-only.
- **Release build uses R8** (`isMinifyEnabled = true`, `isShrinkResources = true`, `app/build.gradle.kts:59-63`);
  debug build has a `.debug` suffix so it never overwrites release data. Signing material comes from a gitignored
  `keystore.properties` or CI env (`app/build.gradle.kts:20-28`).
- **No destructive migration** (`DatabaseModule.kt:27-29`), schema exported (`TaskmoniumDatabase.kt:43-44`).

## Findings


### SEC-01: Health data and personal goals travel in Google cloud backup with the rest of the database
- **Severity / value:** medium · **Effort:** S (decision) / M (split DB file)
- **Evidence:** `app/src/main/res/xml/data_extraction_rules.xml:9-16` includes `domain="database" path="."` for
  both `<cloud-backup>` and `<device-transfer>`; ADR-0015 §5 and "Consequences" ("Health data is more sensitive than
  app usage and now travels in Android backup"); ADR-0016 Consequences; DATA-17 (BACKLOG.md:262) decided "keep" on
  2026-11-30, i.e. *before* fitness (schema v4) and custom goals (v5) existed. Tables now in the backed-up file:
  `fitness_hourly`, `activity_sessions`, `activity_session_values`, `goal_entries` (`TaskmoniumDatabase.kt:33-42`).
- **Why it matters:** (1) The DATA-17 decision was taken for app usage only; the data class has since changed.
  (2) Google cloud backup is end-to-end encrypted with the lock-screen factor only when the device has a PIN/pattern/
  password; without a lock screen it is only encrypted by Google at rest. (3) Health Connect data is subject to
  Google Play's Health Connect / "limited use" policy and the Data safety form; whether OS-managed backup of HC-derived
  data needs disclosure is **unverified** — check the current Play policy text before the health declaration
  (REL-05/07). (4) Unlike usage history, fitness rows are largely **re-derivable** from Health Connect (FIT-06 full
  history import), so backing them up adds sensitivity for little recovery value. Usage history and goal entries are
  *not* re-derivable and are the real reason the backup exists.
- **Options:**
  A) Keep as is; disclose clearly in privacy copy/policy (cheapest; largest exposure).
  B) Move fitness tables to a second Room database file (e.g. `fitness.db`) and exclude it from `<cloud-backup>` while
     keeping it in `<device-transfer>`; after a cloud restore the existing FIT-06 import rebuilds it. Needs a data
     migration from `taskmonium.db` (copy + drop), with a test — M effort, respects "real migrations only".
  C) Exclude the whole database from `<cloud-backup>` (DATA-17 option B) once manual export (DATA-07/14) exists.
     Loses the zero-effort safety net for usage history.
- **Recommendation:** B before any public release that requests health permissions; C only after manual export ships
  and is verified (DATA-18). Re-open DATA-17 with the new data classes listed explicitly.
- **Decision needed from the owner:** yes — do you accept Health-Connect-derived data and personal goal notes in
  Google cloud backup, or should fitness be split out and excluded?

### SEC-02: GoalLogReceiver — safe against spoofing, but de-duplication is in memory only and logs to "today"
- **Severity / value:** low · **Effort:** S
- **Evidence:** `core/work/src/main/AndroidManifest.xml:8-10` (`exported="false"`); `RuleNotifier.kt:108-120`
  (explicit component, `FLAG_IMMUTABLE`, request code = notification id); `GoalLogReceiver.kt:33` (`handled.add(token)`
  in a companion `synchronizedSet`, `:57`); `:34-46` (`goAsync()` + process-wide `CoroutineScope`);
  `LogFromNotificationUseCase.kt:19-21` (logs for the current day, then runs `observeRuleProgress(...).first()` over
  **all** rules).
- **Why it matters:**
  - *Spoofing:* not exported + explicit immutable PendingIntent → other apps cannot send `LOG_GOAL` or alter extras.
    No issue found. (A root/ADB user can, which is out of scope.)
  - *Replay / process death:* the `handled` set lives only as long as the process. If the process dies after the
    entry was written but before `showLogged` replaced the notification (e.g. low-memory kill during cold start), the
    original reminder with its "+1" button is still shown and a second tap logs again. Rare, but it double-counts a
    health-style habit silently. The set also grows without bound for the process lifetime (tiny).
  - *Wrong day:* a reminder posted at 23:50 and tapped at 00:05 logs to the new day, not the reminder's day (the token
    already contains the day, `"uid|remind|2026-12-01"`, but it is not used for the date).
  - *goAsync budget:* the receiver has ~10 s (foreground broadcast) before ANR-like termination; the work includes a
    cold Hilt graph, a Room write and a full rule-progress evaluation (usage + fitness + custom queries). Timing on a
    populated DB is **unverified**; if it exceeds the budget the log is written but the confirmation is lost.
- **Options:** A) Persist the token: store it with the entry (e.g. `note`/a `source_key` column — schema change with
  migration) or in the existing `notifications` DataStore "sent/handled" log, and check it in the same transaction as
  the insert. B) Keep in-memory and accept rare double logs. C) Additionally use the token's day for the entry day,
  and compute only the one rule's progress for the confirmation text.
- **Recommendation:** A (DataStore variant, no schema change) + C. Add a JVM test for "same token twice across a new
  use-case instance logs once" and "token from yesterday logs to yesterday".
- **Decision needed from the owner:** yes (small) — should a late tap log to the reminder's day or to today?

### SEC-03: No in-app way to erase data (usage history, health copy, personal goals)
- **Severity / value:** medium · **Effort:** S (erase all) / L (per-app DNT, already planned)
- **Evidence:** the only `DELETE` queries in `src/main` are per category/rule/entry and the ingestion window
  (`UsageSessionDao.kt:51`, `CategoryDao.kt:33`, `UsageRuleDao.kt:25-33`, `GoalEntryDao.kt:45-48`); no table-wide
  delete or `clearAllTables`. ADR-0015 §5: fitness data is kept on disconnect/revoke. DNT-02..06 (BACKLOG.md:127-131)
  plan per-app erasure only.
- **Why it matters:** A user who disconnects Health Connect or revokes usage access keeps years of sensitive data that
  they can only remove with "Clear storage" or uninstall (and an Android cloud backup copy remains until Google
  expires it). For a public release, a privacy policy normally has to say how users delete their data; Play's
  health-apps policy expectations for deletion are **unverified** for an app without an account. It also matters for
  the owner's own phone: there is no "start fresh" short of clearing app data.
- **Options:** A) "Delete fitness data" on disconnect (prompt: keep / delete) + "Delete all data" in Settings (one
  transaction + clear DataStores + cancel WorkManager + reschedule) — S/M. B) Only document "Clear storage" in the
  privacy text — zero effort, poor UX. C) Wait for DNT epic — covers per-app only.
- **Recommendation:** A, ship with the privacy copy (SET-03a) before any external tester gets the app.
- **Decision needed from the owner:** yes — on Health Connect disconnect, keep (current ADR-0015 §5) or offer delete?

### SEC-04: Database encryption at rest (SQLCipher) — not recommended now
- **Severity / value:** low · **Effort:** M
- **Evidence:** `DatabaseModule.kt:27` plain `Room.databaseBuilder`; no `openHelperFactory`. Android file-based
  encryption already protects `/data/data/<app>` while the device is locked (credential-encrypted storage).
- **Why it matters:** SQLCipher only adds protection against an attacker with root/forensic access to an *unlocked*
  device or a leaked raw DB file. Costs: ~5-15 % query overhead and a larger APK (native lib, 16 KB page alignment to
  check), and **a Keystore-held key is not backed up** — a cloud/device-transfer restore of an encrypted DB would be
  unreadable, which breaks the DATA-17 safety net and the migration story. Room migrations work unchanged.
- **Options:** A) No DB encryption; rely on FBE, keep backups as decided (SEC-01). B) SQLCipher with a key derived
  from a user passphrase (survives restore, but the user must remember it; lost passphrase = lost history).
  C) SQLCipher + Keystore key and exclude the DB from backup (then manual export becomes the only recovery path).
- **Recommendation:** A. Spend the effort on encrypted *exports* (DATA-12) instead, which leave the sandbox.
- **Decision needed from the owner:** no (confirm A).

### SEC-05: Export/import is not built yet — write the hardening rules into DATA-04 before coding
- **Severity / value:** medium (when DATA-01/08 start) · **Effort:** S to specify, M to implement
- **Evidence:** no export/import code in `src/main` (no SAF, zip or CSV code found); `docs/EXPORT_FORMAT.md` §6, §8,
  "Before freezing version 1" (line 178: "Define validation and bounded staging for corrupt/oversized archives");
  format has no fitness or custom-goal files yet (ADR-0016 Consequences, CUS-12).
- **Why it matters:** Import is the first path where *untrusted* bytes enter the app and can overwrite irreplaceable
  history. Known Android pitfalls: zip-slip (`../` entry names; Android 14+ throws `ZipException` for such names only
  when targeting 34+, but explicit checks are still needed for the mirror folder), zip bombs (tiny archive expanding to
  GBs, filling internal storage → SQLite `SQLITE_FULL` on the live DB), huge single CSV rows, malformed numbers/
  timestamps (negative or year-3000 `start_ms` that later break period math), and duplicate/older archives replacing
  newer rows. On export: CSV formula injection when the user opens a CSV with **free text** (custom goal names,
  `goal_entries.note`, app labels, category names) in Excel/Sheets (`=`, `+`, `-`, `@` prefixes); and exports land
  outside the sandbox unencrypted (DATA-12 is P3).
- **Options:** A) Add an "Import safety" section to EXPORT_FORMAT.md now: read only listed files by exact name; cap
  total uncompressed size (e.g. 200 MB) and per-entry ratio; stream-parse; validate every field range; stage into a
  temp DB/table and swap in one transaction only after the whole archive validated; never delete local rows outside
  verified coverage (already stated); keep a pre-import `VACUUM INTO` snapshot (DATA-11) for undo. Export: quote all
  free-text CSV fields and prefix risky leading characters, or keep free text in JSON only. B) Defer until coding.
- **Recommendation:** A, plus move DATA-12 (encrypted archives) from P3 to P2 because exports now include health data.
  Add fitness + custom goals to the format before the first export ships, otherwise "backup" silently omits them.
- **Decision needed from the owner:** yes — should the first export include health data, and should it be encrypted
  by default?

### SEC-06: CI supply chain — actions pinned by tag, no Gradle dependency verification, secrets exposed to the whole build
- **Status:** option B done 2026-12-01: every `uses:` in the four workflows is pinned to a commit SHA (tag kept as a
  comment for Dependabot; resolved with `git ls-remote`). Option A (dependency verification, split release job) and
  the `production` reviewer setting remain for later / the owner.
- **Severity / value:** medium · **Effort:** S
- **Evidence:** `.github/workflows/*.yml` use mutable tags (`actions/checkout@v4`, `gradle/actions/setup-gradle@v4`,
  `ruby/setup-ruby@v1`, `softprops/action-gh-release@v2`, `github/codeql-action/upload-sarif@v3`);
  `release.yml:41-53` decodes the upload keystore and exposes the passwords as env vars to `./gradlew testReleaseUnitTest
  :app:bundleRelease`, i.e. to every Gradle plugin and test on the classpath; `release.yml:10-11`
  `permissions: contents: write` for the whole job; no `gradle/verification-metadata.xml` (Gradle dependency
  verification off). Good: wrapper `distributionSha256Sum` pinned (`gradle-wrapper.properties`), setup-gradle validates
  the wrapper jar, Dependabot covers gradle/actions/bundler (`.github/dependabot.yml`), keystore removed in `always()`
  step, `production` environment scopes secrets, no secrets in git history (checked `git log --diff-filter=A` for
  `*.jks`, `*.keystore`, `keystore.properties`, service-account JSON).
- **Why it matters:** A compromised third-party action tag or a malicious transitive Maven artifact runs in the job
  that holds the upload key, its passwords and the Play service-account JSON. Play App Signing (CICD.md:24) limits the
  blast radius (the upload key is resettable), but a malicious upload to the internal track would install on the
  owner's phone via Play.
- **Options:** A) Pin all actions to commit SHAs (Dependabot keeps SHAs updated) + enable Gradle dependency
  verification (`--write-verification-metadata sha256`) + split release into a build job (no secrets) and a sign/
  upload job that only sees the AAB. B) Only pin actions (S, biggest win). C) Leave as is (acceptable for a private
  repo with one maintainer).
- **Recommendation:** B now, A before a public listing. Require a reviewer on the `production` environment (unverified
  whether set — hosted settings were not inspectable).
- **Decision needed from the owner:** no (hygiene); confirm whether the `production` environment has required reviewers.

### SEC-07: GitHub Release attaches the AAB and R8 mapping file
- **Severity / value:** low · **Effort:** S
- **Evidence:** `release.yml:65-71` uploads `*.aab` and `mapping.txt` to a GitHub Release.
- **Why it matters:** If the GitHub repository is or becomes public, anyone can download the signed bundle and the
  de-obfuscation map (R8 obfuscation becomes moot). Repository visibility is **unverified**. Play Console already
  receives the mapping through Fastlane for crash de-obfuscation.
- **Options:** A) Upload mapping as a workflow artifact (private, retention-limited) instead of a release asset.
  B) Keep, if the repository stays private.
- **Recommendation:** A — it costs nothing and removes a future footgun.
- **Decision needed from the owner:** yes — will the repository ever be public (open source is also a monetization/
  trust option discussed in file 05)?

### SEC-08: Notification content on the lock screen and screenshots in Recents
- **Severity / value:** low · **Effort:** S
- **Evidence:** `RuleNotifier.kt:95-104` and `:54-64` set no `setVisibility`/`setPublicVersion`; no `FLAG_SECURE` or
  `setRecentsScreenshotEnabled` anywhere in `src/main` (grep).
- **Why it matters:** With Android's default "show all notification content", personal reminders ("Take <medication>",
  "Logged. 6 of 8 glasses"), limit warnings ("Instagram: 100 % of 30 min") and fitness reminders are readable on the
  lock screen. Custom goal names are free text and can be very personal. The Recents thumbnail likewise shows the
  last screen. Most usage trackers do nothing here; it is a nice-to-have privacy touch, not a defect.
- **Options:** A) `VISIBILITY_PRIVATE` + a `publicVersion` with a neutral text ("Personal reminder") for the Personal
  channel only. B) A Settings switch "Hide details on lock screen" covering all channels. C) Nothing; users can set
  "hide sensitive content" globally.
- **Recommendation:** A (cheap, no UX cost); skip FLAG_SECURE (it would block the owner's own screenshots).
- **Decision needed from the owner:** no.
- **Status:** A done 2026-12-01: personal reminders and their "Logged." follow-up are `VISIBILITY_PRIVATE` with a
  public version "Personal reminder" (`RuleNotifierTest`). Lock-screen check on a device pending (TRK-09 freeze).

### RES-01: A corrupted SQLite file is silently deleted by the default open-helper callback
- **Severity / value:** high · **Effort:** S/M
- **Evidence:** `DatabaseModule.kt:27-30` builds Room 2.8.5 (`libs.versions.toml`) with the default
  `FrameworkSQLiteOpenHelperFactory` and no custom corruption handling. AndroidX `SupportSQLiteOpenHelper.Callback
  .onCorruption()` is documented to **delete the database file** by default (behavior from AndroidX docs; not
  reproduced here — unverified on device).
- **Why it matters:** This is the one silent "lose everything" path that bypasses the project's rule against
  destructive migration. Causes are rare (storage failure, a crash mid-checkpoint on a bad flash, a bad restore, a
  buggy manual import later), but the result is total loss of history that exists nowhere else (OS log keeps ~7-10
  days), and the next Android cloud backup then overwrites the good copy with the empty DB.
- **Options:** A) Provide an `openHelperFactory` wrapper whose callback, on corruption, **renames** the file to
  `taskmonium.db.corrupt-<ts>` (keeps it for a salvage attempt/export) and records a flag the UI shows ("Your database
  was damaged; history before X was moved aside"). B) A) + daily rotating `VACUUM INTO` snapshot in `noBackupFilesDir`
  (DATA-11, ~a few MB) so recovery is automatic. C) Switch to Room's `BundledSQLiteDriver` (one consistent SQLite) —
  does not change corruption semantics by itself.
- **Recommendation:** A now (small, testable on JVM with a garbage file), B together with the export work.
- **Decision needed from the owner:** no — this aligns with the existing "preserve usage history" rule.
- **Status:** A done 2026-12-01 (D-2): `KeepDamagedOpenHelperFactory` wraps Room's callback; on corruption the file
  and its side files are moved into `noBackupFilesDir/db-copies` (`DatabaseFiles.moveAside`, the newest 3 kept)
  instead of deleted. Settings › Data & backup then says "Your database was damaged", lists the file to save, and
  offers a restore from a backup. Not reproduced on a device.

### RES-02: A failing migration means a crash loop with no rollback copy
- **Severity / value:** medium · **Effort:** S
- **Evidence:** `DatabaseModule.kt:27-30` (no fallback — correct); migrations 1→5 are JVM-tested
  (`core/database/src/test/.../MigrationJvmTest.kt:48-215`), the instrumented `MigrationTest.kt` is pending under the
  TRK-09 freeze (AGENTS.md). Workers and `GoalLogReceiver` open the DB too, so a throwing migration crashes every
  process start, including background ones.
- **Why it matters:** A migration bug (or a device-specific SQLite difference the JVM test does not see) leaves the user
  with an app that crashes on launch. Data is intact, but Play cannot roll back an installed version (downgrade is
  impossible: Room refuses a newer `user_version`), and the next cloud backup copies the half-state. The owner's phone
  is the first and most valuable installation.
- **Options:** A) Before Room opens a DB whose `user_version` < current, copy `taskmonium.db` (+ `-wal`) to
  `noBackupFilesDir/pre-v<N>.db`; keep the last two. A fix release can then re-migrate from the copy. B) Catch the
  open failure at the app root and show a "safe mode" screen (export raw DB via SAF, report). C) Rely on tests only.
- **Recommendation:** A (a few lines, cheap insurance) + run `MigrationTest` on the managed device in CI (not on the
  owner's phone) for every schema bump; the device run on the Pixel 8 Pro stays pending until after 2026-12-07.
- **Decision needed from the owner:** no.
- **Status:** done 2026-12-01 (D-2): before Room opens the database, `DatabaseFiles.copyBeforeUpgrade` copies it when
  its `user_version` is older than this build's (`before-upgrade-v<n>-<time>.db` in `noBackupFilesDir/db-copies`,
  write-ahead log folded in, the newest 2 kept). Settings › Data & backup lists the copies with Save and Restore, so
  a failed migration can be redone from the copy. Not yet run against a real migration on a device.

### RES-03: DataStore files have no corruption handler
- **Severity / value:** medium · **Effort:** S
- **Evidence:** `DataStoreModule.kt:41-60` — four `PreferenceDataStoreFactory.create { ... }` calls without
  `corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }`. `MainActivity` keeps the splash until the
  `user_prefs` read completes (comment in `MainActivity.kt:41`).
- **Why it matters:** A truncated `.preferences_pb` (power loss, restore of a partial file) makes every read throw
  `CorruptionException`. For `user_prefs` this is a launch crash loop; for `ingestion` it stops ingestion (and with it
  history preservation) silently, because `UsageRepository.refresh` maps it to `Failed` and the worker retries 3
  times. Resetting `ingestion`/`notifications`/`health_sync` to empty is safe by design (the ingestor treats a missing
  checkpoint as untrusted and protects stored rows, `UsageIngestor.kt:49-54`); resetting `user_prefs` loses settings
  only.
- **Options:** A) `ReplaceFileCorruptionHandler { emptyPreferences() }` on all four. B) Same, but for `user_prefs` also
  set a "settings were reset" flag shown once. C) Nothing.
- **Recommendation:** A (+B if cheap). Add a JVM test that writes garbage to each file and asserts a clean read.
- **Decision needed from the owner:** no.
- **Status:** A done 2026-12-01: all four files are created through `resilientPreferences` with
  `ReplaceFileCorruptionHandler { emptyPreferences() }`; `CorruptPreferencesTest` writes garbage and reads cleanly.
  B (a "settings were reset" notice) not done.

### RES-04: The owner has no way to learn about crashes, ANRs or background failures
- **Severity / value:** high (for a pilot/release) · **Effort:** S/M
- **Evidence:** ADR-0004 ("Crash reports only via Play Console vitals"); no `UncaughtExceptionHandler`,
  `ApplicationExitInfo`, logging or crash library in `src/main` (grep); INFRA-11 (Timber) is P2 and open
  (BACKLOG.md:33). Worker failures end in `Result.failure()` / `Result.retry()` with the cause discarded
  (`UsageIngestionWorker.kt:35`, `FitnessWorkers.kt:43`, `:85-95`); `RuleCheckWorker.kt:28-33` has no error handling
  at all.
- **Why it matters:** Play vitals only work for Play-installed builds, only for users who opted into "usage &
  diagnostics", and show aggregated stacks with a delay; sideloaded/debug builds on the owner's phone report nothing.
  Background failures (ingestion stopped for days → history gap, see RES-05) are invisible to everyone.
- **Options:**
  A) **Local, no-network diagnostics:** on start, read `ActivityManager.getHistoricalProcessExitReasons()`
     (API 30+, minSdk 31 OK) for crashes/ANRs + a small `UncaughtExceptionHandler` that writes the stack to a capped
     file in `noBackupFilesDir`; record each worker's last success/failure + exception class in DataStore; Settings →
     "Diagnostics" shows them and "Share report" sends text via the share sheet (`ACTION_SEND`, user chooses e-mail).
     Keeps "no INTERNET" and "no data collected". S/M.
  B) **ACRA** with the e-mail/dialog sender (open source, Apache-2.0, no INTERNET needed with the mail sender). Mature,
     but adds a dependency and its reports include logcat/device data that must be trimmed for privacy. S.
  C) **Play Console vitals only** (current plan). Zero effort, blind for the owner's own installs.
  D) A network crash SDK (Crashlytics/Sentry) — breaks ADR-0004 and the Data safety answer. Not recommended.
- **Recommendation:** A (with C as a complement once on Play). Make sure stack traces never include usage data
  (exception messages must not interpolate package names, goal names or HC values).
- **Decision needed from the owner:** yes — A (own diagnostics screen) or B (ACRA)?
- **Status:** A done 2026-12-01 (D-4): Settings › Diagnostics shows the last exit reasons (`ApplicationExitInfo`),
  crashes kept on the phone by an uncaught-exception handler, the last result of every background job, the standby
  bucket, database size and safety copies, with "Share report" (plain text, user-initiated). No network. Play vitals
  is the second source. See ADR-0004.

### RES-05: Gaps in history are silent when ingestion does not run for longer than the OS keeps its log
- **Severity / value:** medium · **Effort:** M
- **Evidence:** `UsageIngestionWorker.kt:47-51` (hourly, `requiresBatteryNotLow`); `docs/USAGE_TRACKING.md:125-137`
  (raw event retention "a few days", not an API contract; TRK-07 bucket backfill still open); `UsageIngestor.kt:199-
  202` handles an untrusted window correctly by starting at the first event the OS still returned — but nothing
  records that the days before it were *not observed*. Earlier review R2 ("zero vs missing days") is still open: a
  missing day renders like an idle day.
- **Why it matters:** Realistic triggers: the app was put in Android's "Restricted" battery mode or the "rare"/
  "restricted" standby bucket (jobs about once a day or less), OEM battery killers (Xiaomi/Huawei/Samsung "deep
  sleep" can stop WorkManager entirely until the app is opened), phone off or battery low for days, usage access
  revoked. After ~7-10 days the OS has purged the events and the days are gone; the UI then shows "0 min" for them,
  goals report "met", and averages drop — wrong data presented as correct. Reboot is fine (WorkManager reschedules
  periodic work after boot), and the Pixel reference device is not affected by OEM killers.
- **Options:** A) Persist coverage: when a run is untrusted, store the uncovered interval (checkpoint → first event)
  as a "gap" row; show gaps as "no data" in charts and exclude them from averages and goal status. B) A)+ TRK-07:
  fill gaps approximately from daily `queryUsageStats` buckets (kept ~7 days daily, weeks/months longer), marked as
  approximate. C) Detect staleness: if the last successful ingestion is > 2 days old, post a notification "Open
  Taskmonium to keep your history" (cheap, catches revoked access too) and show the standby bucket
  (`UsageStatsManager.getAppStandbyBucket()`) in Diagnostics. D) Ask for battery-optimization exemption — Play
  restricts `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`; not justified for an hourly job.
- **Recommendation:** C now (S), A with the R2 "missing vs zero" decision, B later. Do not do D.
- **Decision needed from the owner:** yes — should a day without data show as "no data" (excluded from averages and
  goals) rather than 0?

### RES-06: Background rule check — duplicate or missed notifications on failure
- **Severity / value:** low · **Effort:** S
- **Evidence:** `RuleCheckWorker.kt:28-33`: `post(...)` then `markPosted(...)` with no try/catch; any exception from
  `checkRules.due()` (DB/DataStore/Health Connect) fails the run without a trace (see RES-04). If the process dies
  between `notify` and `markPosted`, the next run (15 min) posts the same reminder again. The sent log lives in the
  `notifications` DataStore, which is excluded from backup (`data_extraction_rules.xml:9-16`), so after a restore
  reminders already shown today on the old phone can re-fire once (acceptable). Positive: `CheckRuleNotificationsUseCase`
  gates each area on a fresh refresh (`:61-66`), so stale data never triggers a wrong notification, and the rule
  check also ingests usage every 15 min when rules exist (partly mitigates RES-05).
- **Options:** A) Mark as posted *before* `notify` for reminders (prefer a missed reminder over a duplicate) and keep
  post-then-mark for limit warnings (prefer a duplicate over a missed 100 % warning); wrap the run in
  `runCatching` and record the failure. B) Leave as is.
- **Recommendation:** A, together with RES-04's failure recording.
- **Decision needed from the owner:** no.
- **Status:** A (ordering) done 2026-12-01: `deliver()` in `RuleCheckWorker.kt` records goal reminders and "goal
  reached" before posting and limit warnings only after they were posted (`DeliverTest`, 3 tests). The
  `runCatching` + failure record done 2026-12-01 with RES-04: each worker records its outcome and error class in
  Diagnostics (`recordRun`).

### RES-07: Clock and time-zone changes — mostly handled, a few edges untested
- **Severity / value:** low · **Effort:** S (tests)
- **Evidence:** `UsageIngestor.kt:181-185` clamps a checkpoint in the future (`coerceAtMost(today)`, clock moved back);
  the R2/R3 range issues of the earlier review were addressed by RANGE-11/12/13 (`git log`: 229908e, 0f88c54);
  sessions keep `day_epoch` from the ingestion zone (`USAGE_TRACKING.md:87`); custom goal entries belong to a local
  day (ADR-0016 §2) and the notification action logs to "today" (SEC-02).
- **Why it matters:** Remaining edges: (1) a manual clock jump of several days forward makes the run "untrusted"
  and writes a `protectedUntil` floor; after the clock is corrected, the stored checkpoint is in the future, so the
  trust window is computed from "today" — plausible but not covered by a test (unverified). (2) Android may rewrite
  usage-event timestamps on a time change; the ingestor's 2-day `DAY_INDEX_MARGIN` covers zones up to 2 days apart
  only. (3) A reminder tapped after crossing midnight or a zone change lands on another day.
- **Options:** A) Add `UsageIngestorPolicyTest` cases: clock +5 days then back; zone change UTC+12 → UTC-12 within a
  day; DST 23/25-hour days for `goal_entries` day assignment. B) Accept as is.
- **Recommendation:** A (JVM only, fits the instrumentation freeze).
- **Decision needed from the owner:** no.
- **Status:** A done 2026-12-01, no code change needed: `UsageIngestorPolicyTest` covers a 5-day jump forward and
  back (the untrusted run's floor stays in real time; after the correction only today is recomputed) and a UTC+12 ↔
  UTC-12 change (the query never starts after the last run); `GoalEntryDayTest` covers entries on the 23 h / 25 h
  DST days and after a zone change. Left as is: sessions recorded while the clock was ahead keep their future
  timestamps and days (they show up on those future days); removing them would need a product rule.
- **Status (clock-ahead rule):** A decided and done 2026-12-01: sessions dated after today are kept but hidden; every
  range query of `UsageRepository` ends at the end of today, so they appear when their day arrives.

### RES-08: The only recovery path is Android backup — unverified, size-capped and at most daily
- **Severity / value:** high · **Effort:** M (manual export, already planned as DATA-01/04/08/14)
- **Evidence:** no export/import code in `src/main`; DATA-03 (verify OS restore) open (BACKLOG.md:265);
  `data_extraction_rules.xml:9-16`; EXPORT_FORMAT.md §6.4 estimates ~25 MB of CSV for 5 years of sessions; AGENTS.md
  records that an earlier connected run **uninstalled the app** on the owner's phone.
- **Why it matters:** (1) Android Auto Backup to Google Drive has a **25 MB per-app quota**; when the backup exceeds it
  the backup stops being updated (the last good one stays) without the app knowing. The DB (sessions + indexes +
  hourly fitness rows + WAL) will cross that within a few years — **size growth unverified**, measure it. Device
  transfer has no such cap. (2) Cloud backup runs roughly once a day only when idle, charging and on Wi-Fi, and only
  if the user enabled Google backup. (3) Restore was never exercised (DATA-03), and backups also copy *bad* states
  (RES-01/02). (4) A debug build (`.debug` suffix) has its own separate data and backup, so the owner's dev installs
  are not covered by the release's backup.
- **Options:** A) Prioritize Phase A of DATA (one-shot export to a user-picked SAF location + import with
  validation, SEC-05) before more features. B) Interim (S): a "Copy database" button using `VACUUM INTO` → SAF
  (DATA-11) — exact, restorable by the same app, zero format work; plus an "Import database copy" for same-app restore.
  C) Rely on Android backup only.
- **Recommendation:** B immediately (it would have prevented the uninstall incident's loss), A next. Log the DB file
  size in Diagnostics (RES-04) and warn when it approaches 20 MB if cloud backup remains the safety net.
- **Decision needed from the owner:** yes — accept a quick raw-DB copy (B) as the interim backup before the open
  export format is done?
- **Status:** quick copy done 2026-12-01 (D-2 A): Settings › Data & backup › "Back up now" writes a `VACUUM INTO`
  copy of the whole database to a file the user picks (Storage Access Framework). "Restore from a backup" checks the
  file first (schema version, sessions, goals, first and last day), keeps the current data as a copy, replaces the
  file and restarts the app. App settings in DataStore are not included. Open: the open export format
  (EXPORT_FORMAT.md, M4), a larger work item not started.
  2026-12-06: "Back up every week" (a scaled-down DATA-15): the user chooses a folder (system folder picker, access
  kept with a persisted URI permission); the first copy is written at once, then a daily `AutoBackupWorker` (battery
  and storage not low) writes `taskmonium-auto-<date>.db` when 7 days have passed and keeps the newest 4. Other files
  in the folder are never touched. Folder and last run live in the device-local DataStore `auto_backup` (not in
  Android backup). Failures show on the row with "choose the folder again". JVM tests `AutoBackupPolicyTest`,
  `AutoBackupTextTest`; the SAF write path needs the on-device check.

### SEC-09: "No INTERNET" is a promise without a guard; library-merged permissions are unreviewed
- **Status:** guard done 2026-12-01: `:app:verifyReleasePermissions` compares the merged release manifest with
  `app/permissions-allowlist.txt` (11 permissions, reviewed) and fails on anything else; run in `ci.yml` and before
  the bundle in `release.yml`. Checked both ways locally. Removing the unused `FOREGROUND_SERVICE` merge is left
  open (needs a device check of WorkManager).
- **Severity / value:** medium (privacy promise, Data safety) · **Effort:** S
- **Evidence:** declared by the project: `PACKAGE_USAGE_STATS` (core/usagestats), `POST_NOTIFICATIONS` (core/work),
  `health.READ_STEPS`, `READ_EXERCISE`, `READ_HEALTH_DATA_HISTORY`, `READ_HEALTH_DATA_IN_BACKGROUND`
  (core/healthconnect). The last merged release manifest on disk (`app/build/intermediates/merged_manifests/release/
  .../AndroidManifest.xml`, built 2026-11-30, i.e. **before** fitness/notifications — stale) also contains
  `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE` and
  `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` merged from WorkManager/AndroidX, and no `INTERNET`. Library exported
  receivers (`DiagnosticsReceiver`, `ProfileInstallReceiver`) are protected by `android.permission.DUMP`; fine.
  No check in `ci.yml` inspects the merged manifest.
- **Why it matters:** ADR-0004's privacy story and the Play Data safety answer "no data collected" depend on the
  absence of `INTERNET`. Any future dependency (an image loader, a charting lib, ACRA's HTTP sender, Play Core,
  Firebase) can add it silently through manifest merging. Health permissions each need a Play justification;
  `READ_HEALTH_DATA_IN_BACKGROUND` and `READ_HEALTH_DATA_HISTORY` are the ones reviewers question most (they are
  justified here by FIT-06/07/14). `FOREGROUND_SERVICE` is unused by the app (WorkManager's foreground service is not
  used).
- **Options:** A) CI step after `assembleRelease`: parse the merged manifest and fail on any permission not in an
  allow-list (at minimum: fail on `android.permission.INTERNET`); in the manifest, `tools:node="remove"` for
  `INTERNET` as belt-and-braces, and for `FOREGROUND_SERVICE` if not needed. B) Manual review per release (REL
  checklist). C) Nothing.
- **Recommendation:** A — a 20-line Gradle task or shell step; it turns the core privacy promise into a test.
- **Decision needed from the owner:** no.

## Status of the earlier review (docs/IMPLEMENTATION_REVIEW.md) in this area

| Earlier item | Status at `3b77a8c` | Evidence |
|---|---|---|
| R1 Preserve restored/partial history | Addressed (TRK-14); OS restore itself still unverified (DATA-03) | `UsageIngestor.kt:47-55, 187-210`; commit 61a813b |
| R2/R3 Period/zone reconciliation, freshness | Addressed (RANGE-11/12/13); clock-jump edges untested → RES-07 | commits 229908e, 0f88c54 |
| R4 Recoverable refresh/permission changes | Addressed for foreground (TRK-13); background failures still invisible → RES-04 | commit 59589f0; `UsageRepository.kt:137-139` |
| R6 Privacy copy vs backup policy | Mostly addressed: onboarding, Settings and the Health Connect rationale mention Android backup (`OnboardingScreen.kt:150`, `SettingsScreen.kt:209-211`, `HealthPermissionsRationaleActivity.kt:55`). Personal goals are not named in the copy; SET-03a still ◐ (device check pending) | BACKLOG.md:238 |
| R5 Foreground semantics | Open (TRK-11) — accuracy, not security; out of scope here | |
| P1 Portability / manual recovery | Open; now the highest data-safety risk → RES-08, SEC-05 | |

## Top 5 to act on

1. **RES-08 — interim backup now:** a "Copy database" (`VACUUM INTO` → SAF) and same-app restore, before more
   features; then the open-format export (DATA Phase A). History older than ~a week exists only in one file today.
2. **RES-01 + RES-02 — never lose the DB silently:** rename (not delete) a corrupt DB and keep a pre-migration copy.
   Small changes that close the last "lose everything" paths.
3. **RES-04 — local diagnostics without network:** `ApplicationExitInfo` + crash file + per-worker last result in a
   Settings "Diagnostics" screen with "Share report". Without it nobody learns about failures.
4. **SEC-01 (+ SEC-03) — decide what health/personal data goes to Google backup and how users delete it:** split
   fitness into a non-cloud-backed file (re-importable) and add "Delete fitness data"/"Delete all data".
5. **SEC-09 + SEC-06 — guard the privacy promise and the release pipeline:** CI fails if `INTERNET` appears in the
   merged manifest; pin GitHub Actions to SHAs. Then RES-03 (DataStore corruption handler) as a 10-minute fix.
