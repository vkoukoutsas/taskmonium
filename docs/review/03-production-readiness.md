# 03 Production readiness (Google Play)

- **Progress:** done (2026-12-01, at `3b77a8c`). Covered: AGENTS/PLAN/BACKLOG/CICD/TESTING/ADR-0010/11/15,
  build files, module manifests and the merged debug manifest, CI workflows, Fastlane metadata, app resources,
  Settings/onboarding/rationale screens; Play policies checked on the web on 2026-12-01. 25 findings (PROD-01..25).
- **Scope:** what Taskmonium 0.1.0 still needs before a closed test and a production release on Google Play:
  policy declarations, store listing, release engineering, quality, pending tests, legal and support.
- **Classification per item:** *Play blocker* (Play rejects or the release cannot proceed), *strongly recommended*
  (likely rejection risk, bad reviews or lost data), *nice to have*.
- Policy claims are dated and sourced; re-check them in Play Console when you submit, because Play changes the
  forms and deadlines often.

## Findings

### What is already in good shape (no action)

- `applicationId` final (INFRA-01); release build has R8 + resource shrinking (`app/build.gradle.kts:59-63`); CI
  builds the R8 release on every PR (`.github/workflows/ci.yml`).
- `release.yml` builds a signed AAB from a `vX.Y.Z` tag, uploads to the internal track with the R8 mapping,
  `promote.yml` moves the same binary with a staged rollout (default 10 %). Play App Signing + upload key is the
  documented model (`docs/CICD.md`).
- No `QUERY_ALL_PACKAGES`: `<queries>` for LAUNCHER/HOME intents only (`core/usagestats/src/main/AndroidManifest.xml`).
  No INTERNET, no exact alarms, no foreground service, no accessibility service (grep 2026-12-01).
- `targetSdk 37`, `minSdk 31` (`gradle/libs.versions.toml:16-19`); edge-to-edge (`MainActivity.kt:38`), predictive
  back opt-in (`android:enableOnBackInvokedCallback="true"`), adaptive navigation (`NavigationSuiteScaffold` in
  `TaskmoniumApp.kt`), adaptive icon with a monochrome layer.
- Health Connect rationale activity and the Android 14+ `VIEW_PERMISSION_USAGE` alias exist
  (`app/src/main/AndroidManifest.xml:50-67`).

### PROD-01: Closed test with 12 testers for 14 days before production (personal account)
- **Class:** Play blocker (for production; not for internal testing) · **Effort:** M (calendar time: ≥ 14 days +
  up to 7 days review)
- **Evidence:** Play Help "App testing requirements for new personal developer accounts" (read 2026-12-01,
  [answer/14151465](https://support.google.com/googleplay/android-developer/answer/14151465)): personal accounts
  created after 2023-11-13 need "a minimum of 12 testers who have been opted in continuously for at least 14 days"
  in a **closed** test; Production stays disabled until then. The "Apply for production" form asks about tester
  recruitment, feature coverage, feedback, target audience, value, expected installs and changes made. Review
  "usually takes seven days or less". ADR-0010 already notes the rule.
- **Missing:** no developer account yet (REL-01 ☐), no tester group, no feedback channel for testers.
- **Options:** A) Personal account, recruit 12+ real testers (friends/family with Android ≥ 12; a Google Group as
  the tester list) — free, slow, engagement is checked. B) Organization account (needs a D-U-N-S number and a legal
  entity) — exempt from the rule but heavier verification and a public organisation identity. C) Stay on the
  internal track forever (ADR-0010 default) — no rule applies, ≤ 100 testers, no public listing.
- **Recommendation:** decide first whether a public launch is the goal (ties to monetization, file 05). If yes:
  A, and start recruiting while the remaining blockers are fixed; ask testers to use each area (Screen time,
  Fitness, Goals, Personal) and give feedback through a simple email or form, and keep notes for the form.
- **Decision needed from the owner:** yes — public launch on production, or internal track only? Personal or
  organization account?

### PROD-02: Target API level and yearly bump
- **Class:** compliant today; recurring obligation · **Effort:** S per year
- **Evidence:** `gradle/libs.versions.toml:18` `targetSdk = "37"`. Play Help "Target API level requirements"
  (read 2026-12-01, [answer/11926878](https://support.google.com/googleplay/android-developer/answer/11926878)):
  new apps and updates must target API 36 since 2026-08-31 (extension possible to 2026-11-01). 37 exceeds it.
- **Missing:** nothing now. The recurring targetSdk task from ADR-0011 is not in the backlog.
- **Recommendation:** add a yearly "targetSdk bump + behaviour-change review" item; Play usually requires
  API N-1 by 31 August each year.
- **Decision needed from the owner:** no.
- **Status:** done 2026-12-06: BACKLOG REL-09, next by 2027-08-31.

### PROD-03: Health apps declaration in Play Console (Health Connect data types)
- **Class:** Play blocker · **Effort:** S (form) + review time
- **Evidence:** `core/healthconnect/src/main/AndroidManifest.xml` requests `READ_STEPS`, `READ_EXERCISE`,
  `READ_HEALTH_DATA_HISTORY`, `READ_HEALTH_DATA_IN_BACKGROUND`. Android Developers "Publish your health app on Google
  Play" (read 2026-12-01, [declare-access](https://developer.android.com/health-and-fitness/health-connect/declare-access)):
  fill the **Health apps** form under App content, choose the features (here: *Health and fitness → Activity and
  fitness*) and justify **each** data type; without approval a published app gets "can't access Health Connect" for
  users. Play Help "Health Connect policy requirement FAQs" (read 2026-12-01,
  [answer/12991134](https://support.google.com/googleplay/android-developer/answer/12991134)): fitness tracking is
  a permitted use; access must be tied to a user-facing feature; no ads/sale/transfer of health data.
- **Missing:** the justification texts. Background and history need the strongest wording because they are
  broader than "show today's steps".
- **Options:** A) Declare all four (current build). B) Drop `READ_HEALTH_DATA_HISTORY` for v1 (import only 30
  days before the first grant): simpler review, loses the full-history feature. C) Drop background too (sync only
  when the app opens): fitness reminders become unreliable.
- **Recommendation:** A, with concrete texts drafted now in `docs/` (one paragraph per permission: what the user
  sees — Fitness tab history chart, hourly catch-up for reminders). Keep B as a fallback if review refuses it.
- **Decision needed from the owner:** yes — keep full-history import and background reads in the first public
  build, accepting a possibly longer review?
- **Decision 2026-12-06: A** — declare all four permissions. Justifications drafted in
  [PLAY_DECLARATIONS.md](../PLAY_DECLARATIONS.md); B stays the fallback if review refuses.

### PROD-04: Privacy policy URL, the same one shown in Health Connect and in the app
- **Class:** Play blocker · **Effort:** S–M
- **Evidence:** REL-07 ☐, SET-03 ☐. Health Connect docs (above): the policy on the Play listing "must be the same
  privacy policy that is displayed to users when they click the privacy policy link in Health Connect". Today the
  rationale screen shows only in-app text and no link (`HealthPermissionsRationaleActivity.kt:39-60`). Play's
  Health Connect FAQ requires the policy to cover what is collected, how it is used/stored/shared, **retention and
  deletion**, and security, and to be reachable from the app and the listing. Play's User Data policy requires a
  policy for any app handling personal and sensitive data, which usage history and health data are.
- **Missing:** a hosted policy page; a link from the rationale screen, Settings → About and onboarding; a statement
  on retention and deletion (today: imported fitness data is kept after disconnect, there is no "delete all data"
  action except clearing app storage — see PROD-12).
- **Options (hosting without a website):** A) **GitHub Pages** from a small public repo (e.g. `taskmonium-site`,
  free, HTTPS, versioned with git; the main repo can stay private). B) A Google Sites page — free, no git history.
  C) A page in a public GitHub repo/Gist rendered by GitHub — works but looks unofficial and the URL is long.
  D) A paid policy generator host — unnecessary for a no-network app.
- **Recommendation:** A. One page with the policy (EN, plus EL if the listing is translated), a support email and
  a short "how to delete your data" section; reuse the text in the rationale screen and show the URL there and in
  Settings. Version the policy date in the page.
- **Decision needed from the owner:** yes — which hosting (GitHub Pages recommended) and which public contact
  email?
- **Decision 2026-12-06: A** — GitHub Pages from this repository (`site/`), URL
  `https://vkoukoutsas.github.io/taskmonium/privacy.html`, and a dedicated email (PROD-11; placeholder
  `vkoukoutsas@placeholder.com` until it exists).
- **Status:** code done 2026-12-06: `site/privacy.html` (stored data, where it goes, Android backup, retention and
  deletion, health disclaimer, contact) and a manual `pages.yml` workflow; the app links it from Settings › Privacy &
  about, both onboarding pages and the Health Connect rationale screen (`core:ui` `AppLinks`). **Not published yet:**
  Settings › Pages › Source = GitHub Actions, then run "Pages". GitHub Pages on a free account needs a public
  repository (a private one needs GitHub Pro); otherwise fall back to a small public `taskmonium-site` repo with the
  same files.

### PROD-05: Health data security wording ("encryption at rest") and backup
- **Class:** strongly recommended (review risk) · **Effort:** S (wording) or M (encryption)
- **Evidence:** Play Health Connect FAQ (above) asks for protections including "data encryption both at rest and in
  transit". The Room database is plain SQLite; Android file-based encryption protects it at rest on the device.
  `data_extraction_rules.xml` puts the whole database (now including fitness data and personal entries) into Google
  cloud backup and device transfer (DATA-17, ADR-0015 consequence). Detailed security analysis belongs to file 02.
- **Options:** A) Rely on Android file-based encryption and Android backup's end-to-end encryption (with a screen
  lock) and state it in the policy — no code. B) Exclude health tables from cloud backup (needs a separate database
  file, schema work). C) SQLCipher — adds a native library, key management and a migration; disproportionate.
- **Recommendation:** A, worded carefully in the privacy policy and Data safety form ("encrypted on the device by
  Android; Android backup is end-to-end encrypted when the device has a screen lock"); revisit B with DATA-07.
- **Decision needed from the owner:** yes — accept A for v1?

### PROD-06: Usage access (`PACKAGE_USAGE_STATS`): no declaration form, but disclosure and review risk
- **Status:** doc statement fixed 2026-12-01 (CICD.md, correction note in ADR-0010); the privacy-policy link and
  listing text remain with PROD-04/09.
- **Class:** strongly recommended · **Effort:** S
- **Evidence:** Play Help "Permissions and APIs that access sensitive information" (read 2026-12-01,
  [answer/9888170](https://support.google.com/googleplay/android-developer/answer/9888170)) lists the permissions
  that need a declaration form (SMS/Call log, `QUERY_ALL_PACKAGES`, background location, Health Connect,
  `USE_EXACT_ALARM`, full-screen intent, accessibility, all-files, photo/video, install packages) and does **not**
  mention `PACKAGE_USAGE_STATS`. `docs/CICD.md` ("Play requires a Permissions declaration for
  `PACKAGE_USAGE_STATS`") and ADR-0010 are therefore inaccurate as of this date. Usage history and the installed-apps
  list are still personal and sensitive data under the User Data policy, and reviewers look at whether the
  permission matches the app's core purpose and listing.
- **Present:** onboarding explains the purpose and the on-device processing before opening Usage access settings
  (`feature/onboarding/.../OnboardingScreen.kt:141-158`) — a good prominent disclosure.
- **Missing:** a privacy-policy link on that page (SET-03a ◐ "on-device check pending"); a listing that says clearly that screen-time tracking is the core purpose
  (see PROD-09); a review video is not required but helps if a reviewer asks.
- **Recommendation:** fix the CICD.md/ADR-0010 statement; keep the onboarding page that explains *why* Usage access
  is needed before sending the user to Settings, with a link to the privacy policy; check Play Console → App content
  → "Sensitive app permissions" on the first upload in case Play adds a prompt.
- **Decision needed from the owner:** no.

### PROD-07: Data safety form answers
- **Class:** Play blocker (form must be submitted) · **Effort:** S
- **Evidence:** Play Help "Data safety section" (read 2026-12-01,
  [answer/10787469](https://support.google.com/googleplay/android-developer/answer/10787469)): data "only processed
  locally on the user's device and not sent off device" is not collected; apps that collect nothing must still fill
  the form and link a privacy policy. The page does not mention Android Auto Backup. Merged manifest (debug,
  2026-12-01): no INTERNET; `ACCESS_NETWORK_STATE` comes from WorkManager and sends nothing. REL-05 ☐ owns the
  verification.
- **Draft answers:** *Does your app collect or share any of the required user data types?* **No.** Encryption in
  transit: not applicable. Deletion: the user deletes everything by clearing storage or uninstalling (PROD-12).
  Android backup is OS-managed to the user's own Google account, not to the developer — this is the commonly
  accepted reading but is not stated on the page; mention it in the privacy policy to be transparent.
- **Risk:** if a future feature adds INTERNET (crash reporting, sync, ads for monetization — file 05), the answers
  change to "collected" and a new review starts.
- **Recommendation:** answer "no data collected/shared", keep the reasoning in a `docs/PLAY_DECLARATIONS.md` (or in
  REL-05) together with the merged-manifest evidence, and re-check it on every permission change.
- **Decision needed from the owner:** no (unless monetization adds network use).
- **Status:** done 2026-12-06: [PLAY_DECLARATIONS.md](../PLAY_DECLARATIONS.md) holds the Data safety answers with
  evidence and re-check triggers, plus drafts for the Health apps declaration (PROD-03, pending its decision) and the
  smaller forms. REL-05 ◐ verifies them on the release build.

### PROD-08: Notifications, background work and foreground services
- **Class:** compliant; verification pending · **Effort:** S
- **Evidence:** `POST_NOTIFICATIONS` from `core/work` (runtime permission asked from the Goals tab). Merged debug
  manifest (2026-12-01) contains WorkManager's `SystemForegroundService` and `FOREGROUND_SERVICE` but **no
  `foregroundServiceType`**, and no `SCHEDULE_EXACT_ALARM`/`USE_EXACT_ALARM`/`USE_FULL_SCREEN_INTENT` — so no FGS or
  exact-alarm declaration is needed. Reminders run from periodic WorkManager (15 min) and can be delayed by Doze;
  TESTING.md lists "actual posting and timing of the 15-minute check under Doze" as pending.
- **Missing:** device evidence of reminder timing (GOAL-06/FIT-14/CUS-08/09 device checks).
- **Recommendation:** keep it this way (no exact alarms: they would need a declaration and justification). If a
  long Health Connect history import later uses `setForeground`, it would need `foregroundServiceType="dataSync"`
  (or `health`), a permission and the FGS declaration form — avoid unless needed.
- **Decision needed from the owner:** no.

### PROD-09: Store listing text is out of date and assets are missing
- **Class:** Play blocker (assets) + strongly recommended (accuracy) · **Effort:** M
- **Evidence:** `fastlane/metadata/android/en-US/full_description.txt` still says "Coming soon: group apps into
  categories, and set daily goals and limits" and does not mention Fitness/Health Connect, notifications or personal
  goals; `short_description.txt` covers screen time only. No `images/` folder (icon 512×512, feature graphic
  1024×500, phone screenshots) under `fastlane/metadata`; `Fastfile` has `TODO(REL-06): screenshots lane`. REL-06 is
  P3 "only for a public launch". Play requires an app icon, a feature graphic and at least two screenshots before a
  listing can be published (Play Console requirement as of 2026-12-01; check the Store listing page).
- **Why it matters:** an inaccurate description is a Metadata-policy risk, and Health Connect reviewers compare the
  declared features with the listing. Personal health/usage apps also need to state that they are not medical
  devices (PROD-12).
- **Options for screenshots:** A) Manual screenshots from the Pixel with demo data — fastest, but personal data must
  not leak (app names, health numbers). B) Compose screenshot tests (INFRA-13, Roborazzi) with fake data feeding a
  fastlane `screenshots` lane — reproducible, also gives UI regression tests, more work. C) Emulator with a seeded
  debug database.
- **Recommendation:** rewrite the descriptions now (EN; EL if PROD-17 adds Greek), make the icon and feature graphic
  from the existing adaptive-icon vector, and take 4–6 screenshots with C (seeded emulator) for the closed test;
  move to B later. Choose the category (Productivity fits a screen-time tracker; Health & Fitness fits the Health
  Connect part), tags, and fill the content rating questionnaire (IARC; expected "Everyone") and target audience
  (adults; avoid declaring children, which triggers the Families policy).
- **Decision needed from the owner:** yes — app category, and whether the listing leads with screen time or with
  goals (ties to the UX review in file 04).
- **Status:** text done 2026-12-06: title "Taskmonium: Screen Time Goals" (29/30), short description (80/80) and full
  description (~1,800/4,000) cover screen time, categories, limits and goals, personal goals, optional fitness, backups,
  fitness deletion, the "not a medical device" line and the policy URL. Leads with screen time; the category is still
  the owner's choice. Graphics and screenshots are still missing.

### PROD-10: About screen: privacy policy link, open-source licenses, version, contact
- **Class:** strongly recommended (attribution notices for Apache-2.0 dependencies; the policy link is needed for
  PROD-04) · **Effort:** S
- **Evidence:** SET-03 ☐ ("open-source licenses and a privacy statement to About before distribution"). Settings has
  only "Version" (`SettingsScreen.kt:218`) and an on-device privacy line (`:205`); grep finds no licenses, privacy
  policy link, `mailto:` or feedback entry in `feature/`. No licenses plugin in `gradle/libs.versions.toml`.
- **Options:** A) Google `oss-licenses-plugin` + `play-services-oss-licenses` activity — adds a Play services
  dependency and its own (non-Compose) UI. B) **AboutLibraries** (Apache-2.0, Gradle plugin + Compose UI) — no
  network, Compose-native, widely used. C) A hand-written static list — drifts with Dependabot updates.
- **Recommendation:** B, on a Settings → About page that also shows the privacy-policy link, version/build, a
  "Send feedback" `mailto:` (no INTERNET needed: it opens the mail app) and the health disclaimer.
- **Decision needed from the owner:** no (library choice is technical); yes for the public email address (PROD-11).
- **Status:** B done 2026-12-06 except the owner decisions: AboutLibraries 15.3.0 (plugin on `:app`, licenses read
  from build-time `aboutlibraries.json`, no network). Settings › Privacy & about shows the privacy statement, a health
  disclaimer, the version and "Open-source licenses". Release manifest guard and on-device check pending.
  2026-12-06: "Privacy policy" (browser) and "Send feedback" (`mailto:` with app and Android version only) rows added
  after decisions 2A/PROD-11; the address is a placeholder (`AppLinks.FEEDBACK_EMAIL`, `TODO(PROD-11)`).

### PROD-11: Support channel and developer contact
- **Class:** Play blocker (a contact email is mandatory in the listing) · **Effort:** S
- **Evidence:** no support address anywhere in the repo (grep). Play shows the developer email publicly on the
  listing; the developer account identity is verified by Google.
- **Options:** A) A dedicated address (a new mailbox or an alias) — separates support from private mail. B) Personal
  address — simplest, exposes it publicly. C) GitHub issues on a public repo — needs a GitHub account from users;
  not suitable for general users.
- **Recommendation:** A, also used in the privacy policy and the About page; answer public feedback through Play's
  review replies.
- **Decision needed from the owner:** yes — which address and developer name to publish?
- **Decision 2026-12-06: A**, a dedicated address. Until it exists the app (`AppLinks.FEEDBACK_EMAIL`,
  `TODO(PROD-11)`) and `site/` use the placeholder `vkoukoutsas@placeholder.com`; replace it in both before the policy
  is published or a build goes to testers.

### PROD-12: Data deletion, retention statement and health disclaimer
- **Class:** strongly recommended (Data safety asks about deletion; the Health Connect FAQ asks the policy to cover
  retention and deletion) · **Effort:** S–M
- **Evidence:** ADR-0015 §5: fitness data is kept after disconnect/revoke; `HealthPermissionsRationaleActivity.kt:58`
  "Data already imported stays in the app". No in-app "delete all data" or "delete fitness data" action (grep). The
  Data safety form asks whether users can request deletion (PROD-07 source). No text says the app gives no medical
  advice.
- **Options:** A) State in the policy that all data is on the phone and is deleted by uninstalling or clearing app
  storage (Android Settings) — no code. B) Add "Delete imported fitness data" to Settings → Health Connect and a
  "Delete all data" to Data & backup — clearer for Health Connect review and for users who disconnect; needs a
  confirmation and an export-first hint to respect the history-preservation rule. C) Both.
- **Recommendation:** A for the closed test; B ("delete fitness data" at least) before production, since health data
  is the more sensitive part and can be re-imported from Health Connect. Add a one-line disclaimer ("for personal
  information; not medical advice") to About and the listing.
- **Decision needed from the owner:** yes — add an in-app delete for fitness data (and for everything) before
  production?
- **Status:** B for fitness done 2026-12-06: Settings › Fitness › "Delete fitness data" (shown even with fitness
  hidden; not while an import runs) asks for confirmation, disconnects Health Connect when connected, then deletes
  every hour, session and session value in one transaction under the sync mutex and resets the import state
  (`HealthConnectSync.deleteAll`); connecting again imports the history again. The policy and the rationale screen
  describe it; the disclaimer is in About, the policy and the listing. "Delete all data" is still open (clearing app
  storage covers it, as the policy says).

### PROD-13: Play account, app creation, upload key and the first upload
- **Status:** gaps 1–2 handled 2026-12-01 with option A: `release.yml` saves the AAB + mapping as a workflow artifact
  before Fastlane; CICD.md documents the first manual upload and "never upload a local AAB" (the fallback `1000` is
  kept so sideloaded builds aren't downgrades). Gap 3 (account, upload key and its backup) is still open.
- **Class:** Play blocker · **Effort:** S (plus account verification time)
- **Evidence:** REL-01..04 all ☐. `docs/CICD.md` documents Play App Signing with an upload key, the `keytool`
  command and the GitHub `production` environment secrets. `release.yml` decodes the keystore, builds
  `:app:bundleRelease` and runs `fastlane android internal` **before** any artifact is saved; the GitHub Release step
  (which keeps the AAB and `mapping.txt`) runs only if the Play upload succeeded.
- **Gaps:**
  1. The Play Publishing API cannot upload to an app that has never had a build uploaded in Play Console (REL-03
     "first manual upload" exists for this). If the first `v0.1.0` tag runs before that, the job fails at Fastlane
     and no AAB is kept.
  2. The local fallback `versionCode` is `1000` (`app/build.gradle.kts:17`), the same as the tag `v0.1.0`
     (0·1 000 000 + 1·1 000 + 0). A first manual upload of a locally built AAB would consume `1000`, and the CI
     upload of tag `v0.1.0` would then be rejected as a duplicate version code.
  3. The upload key and its passwords exist only as a plan; an offline backup is required (resettable through Play
     support, but that takes days).
- **Options for the first upload:** A) Add an `upload-artifact` step before Fastlane (or a `workflow_dispatch` input
  "build only") so the first tagged build produces an AAB to upload by hand — keeps one versioning path. B) Build the
  first AAB locally with `VERSION_CODE=1000 VERSION_NAME=0.1.0` and start CI tags at `v0.1.1`. C) Upload a
  throw-away `versionCode 1` build manually — wastes nothing but confuses the history.
- **Recommendation:** A (small workflow change), then REL-04 (service account with release-manager rights on this
  app only). Store the upload keystore and passwords in a password manager plus an offline copy.
- **Decision needed from the owner:** yes — which first-upload path (A recommended)? Tags stay owner-only.

### PROD-14: Release pipeline robustness (version codes, changelogs, reproducibility)
- **Class:** strongly recommended · **Effort:** S
- **Evidence:** `release.yml` derives `versionCode = MAJOR*1e6 + MINOR*1e3 + PATCH`; a rejected or broken upload can
  only be replaced by a new PATCH tag (fine, but document it). `Gemfile` is tracked, `Gemfile.lock` is not
  (`git ls-files Gemfile*`), so `bundler-cache: true` resolves Fastlane versions afresh on every release. The
  `internal` lane sets `skip_upload_metadata: true`; `changelogs/default.txt` says only "Bug fixes and
  improvements." and there is no `CHANGELOG.md`; whether Fastlane sends the changelog with `skip_upload_metadata`
  must be checked on the first run. Release job runs `testReleaseUnitTest` only (no lint/detekt — relies on main
  being green). Third-party actions are pinned to major tags (`@v4`, `@v2`), not commit SHAs, in a job that holds
  the signing secrets.
- **Recommendation:** commit `Gemfile.lock`; keep a short `CHANGELOG.md` and copy each version's notes to
  `changelogs/<versionCode>.txt` (Play "What's new", ≤ 500 chars); require a green CI run on the tagged commit
  (INFRA-04 branch protection ◐); pin `softprops/action-gh-release` and `ruby/setup-ruby` to SHAs (Dependabot keeps
  them current); add required reviewers to the `production` environment as a second confirmation.
- **Decision needed from the owner:** no.
- **Status:** partly done 2026-12-06: `CHANGELOG.md` added; BACKLOG REL-10 tracks the rest. `Gemfile.lock` waits for
  a first `bundle install` (no Ruby on the dev PC). Actions were already pinned to SHAs (SEC-06).

### PROD-15: Crash and ANR visibility without network
- **Class:** strongly recommended · **Effort:** S
- **Evidence:** no INTERNET by design (ADR-0004), INFRA-11 ☐ (logging, "no crash SDK"). `release.yml` and the
  `internal` lane upload `mapping.txt`, so Play Console can de-obfuscate stack traces. Play vitals collects crashes
  and ANRs through Android/Play services from users who opted into usage & diagnostics sharing — it does not need the
  app's INTERNET permission. No native code (no `.so` dependencies found), so no native symbols are needed.
- **Gaps:** vitals only appear with enough users and some delay; closed-test feedback is the main signal. No local
  diagnostics a tester can send (last sync/ingestion errors, versions).
- **Options:** A) Vitals + mapping only (current). B) Add a local "Copy diagnostics" in About (app version, Android
  version, last ingestion/sync status and error types, no usage data) shared through the mail app — no network,
  user-initiated. C) A crash SDK (Crashlytics, Sentry) — needs INTERNET, changes Data safety, contradicts ADR-0004.
- **Recommendation:** A + B. Also enable the Play **pre-launch report** for the closed track (it cannot grant Usage
  access, so expect it to see mostly onboarding; it still catches startup crashes and accessibility warnings).
- **Decision needed from the owner:** no (C would be a product decision and is not recommended).

### PROD-16: The owner's own history when moving from the debug build to the Play build
- **Class:** strongly recommended (data loss for the most important user) · **Effort:** L (depends on M4)
- **Evidence:** debug builds use `applicationIdSuffix = ".debug"` (`app/build.gradle.kts:56`), so the Play build is a
  separate app with an empty database (ADR-0010: "export → import → device alias"). DATA-01 export, DATA-08 import,
  DATA-09a reconciliation and CUS-12 (personal entries) are all ☐. Android keeps only a limited window of usage
  events, so the Play build cannot back-fill older screen time; personal goal entries cannot be re-imported from
  anywhere (PLAN.md MC). Fitness can be re-imported from Health Connect.
- **Options:** A) Finish M4 phase A (export + import) before switching phones' daily app to the Play build. B) Keep
  using the debug build daily and install the Play build alongside for the closed test only, accepting two
  histories until A exists. C) One-off developer tool: copy the debug database into the release app with `adb`
  (`run-as` works only for debuggable builds, so it would need a debuggable release variant) — fragile and risks the
  daily phone (AGENTS.md).
- **Recommendation:** B for the closed test, A before production (other users will also change phones; Android
  backup is the only safety net today and DATA-03 has not verified it).
- **Decision needed from the owner:** yes — is export/import (M4 phase A) a production prerequisite? Recommended yes.

### PROD-17: Localization — UI text is hard-coded in Kotlin
- **Class:** nice to have for an English-only launch; strongly recommended before translating · **Effort:** M–L
- **Evidence:** `app/src/main/res/values/strings.xml` has 5 strings (app name, tab labels) and is the only
  `strings.xml` in the repo; no `values-*` folders. `src/main` Kotlin has 117 `Text("…")` literals and one
  `stringResource(` call (grep 2026-12-01), plus literals in notification texts, dialogs and content descriptions.
  I18N-01 ☐ ("strings.xml per module; plurals for durations; Greek translation"). Plurals ("1 glass" / "5 glasses")
  are built in code.
- **Options:** A) Launch in English only, listing in English; extract strings later — fastest; the app looks
  English-only to Greek users and per-app language settings show nothing. B) Extract to per-module `strings.xml` with
  `plurals` before production, translate later — mechanical but touches every screen; also enables per-app language
  (`localeConfig`). C) B plus Greek before launch.
- **Recommendation:** A for the closed test, B before production (it also fixes plural grammar and makes TalkBack
  labels consistent); C if the Greek market matters for monetization (file 05).
- **Decision needed from the owner:** yes — which languages at launch?

### PROD-18: Accessibility verification
- **Class:** strongly recommended (not a Play blocker; pre-launch report flags issues) · **Effort:** M
- **Evidence:** A11Y-01 ◐ (P1): "chart and selected range semantics, TalkBack, 200% font size, touch targets and
  dialogs on reference hardware" not verified on device. Semantics/contentDescription are used in 29 files (charts,
  tiles, rows), and CUS-06 specifies 48 dp targets — good groundwork, unverified.
- **Recommendation:** one manual pass on the Pixel (TalkBack through each tab, font size 200 %, display size
  largest, dark theme, color-blind check of status colors — red/amber/green tiles need a text or icon cue), and run
  Android Studio's Accessibility Scanner; fix before the closed test the issues that block a journey.
- **Decision needed from the owner:** no.

### PROD-19: Dark theme flash at start
- **Status:** done 2026-12-01 with a `values-night` override (dark window, `#141218`); lint passes. Follows the
  system setting: if the in-app theme is forced against the system, the first frame still uses the system's color.
  Look on the device with the next sideload.
- **Class:** nice to have · **Effort:** S
- **Evidence:** `app/src/main/res/values/themes.xml`: `Theme.Taskmonium` (post-splash window theme and the Health
  rationale activity theme) has parent `android:Theme.Material.Light.NoActionBar` and there is no `values-night`.
  Compose theming handles dark mode (`core/designsystem/.../Theme.kt`), but the window background before the first
  Compose frame is light, so dark-mode users can see a white flash.
- **Recommendation:** use a DayNight parent (`Theme.Material3.DayNight.NoActionBar` needs the Material Components
  dependency; alternatively `android:Theme.DeviceDefault.DayNight` or a `values-night` override with a dark window
  background).
- **Decision needed from the owner:** no.

### PROD-20: Tablets, foldables and large screens
- **Class:** nice to have (strongly recommended only if tablets are targeted) · **Effort:** S (check) to M
- **Evidence:** `NavigationSuiteScaffold` with `currentWindowAdaptiveInfoV2()` switches bar/rail by window size
  (`TaskmoniumApp.kt:51-56`); no orientation lock in the manifest. Targeting API 36+ means Android ignores
  orientation/resizability restrictions on large screens, so every screen will be shown resizable anyway. No
  two-pane layouts; never tested on a tablet or foldable emulator.
- **Options:** A) Ship to all devices and check each tab on a tablet and foldable emulator (no crash, readable,
  no stretched full-width lists). B) Exclude tablets in the Play device catalog — not needed and reduces reach.
  C) Add list-detail layouts (Today → App detail) — better tablet quality, more work.
- **Recommendation:** A now, C after launch if tablet installs appear in Play statistics.
- **Decision needed from the owner:** no.

### PROD-21: Pending instrumented and device verification
- **Class:** Play-independent but release blocker for the owner's data safety · **Effort:** M (mostly calendar)
- **Evidence:** AGENTS.md freeze: no instrumentation before TRK-09 ends and not before 2026-12-07. Not run on a
  device yet: `core/database/src/androidTest/.../MigrationTest.kt` (`migrateAll_fromV1_toLatest_keepsSessionsAndRules`,
  1→5), `UsageSessionDaoTest` (incl. `replaceFrom`), `AppNavigationTest` (ignored scaffold, INFRA-06 ◐). Device weeks
  and checks open: TRK-09 ◐ (7-day accuracy), FIT-15 ☐, CUS-13 ☐, GOAL-06/08/14/16 device checks, SET-04 Key
  Chain, SET-03a copy, DATA-03 ☐ (cloud backup and device transfer restore), REL-08 ☐ (signed release install and
  recovery). TESTING.md: the R8 release build was "not re-run" in the 2026-11-30 bundled pass; fitness (Health
  Connect client) and custom goals (notification receiver) were added after the last recorded R8 device run.
- **Recommendation (order):** after 2026-12-07 and TRK-09: 1) managed-device run (`pixel9Api37DebugAndroidTest`) of
  MigrationTest 1→5 and DAO tests on the emulator, never on the daily phone; 2) build the signed release AAB/APK and
  smoke-test it on an emulator or spare device (R8 + Health Connect + notification action + WorkManager); 3) DATA-03
  restore test on a disposable install; 4) FIT-15/CUS-13 weeks can overlap with the closed test. Record skipped
  tests per AGENTS.md.
- **Decision needed from the owner:** yes — is a spare/disposable Android device available for REL-08 and DATA-03,
  or should those run on emulators only?

### PROD-22: Staged rollout and release monitoring routine
- **Class:** strongly recommended · **Effort:** S
- **Evidence:** `promote.yml` + `Fastfile` `promote` lane: production gets `rollout: 0.1`, `release_status:
  inProgress`; there is no lane or documented step to increase or halt a rollout (done by hand in Play Console).
- **Recommendation:** document a short runbook in `docs/CICD.md`: 10 % → watch vitals (crash and ANR rate against Play's
  bad-behaviour thresholds) and reviews for 2–3 days → 50 % → 100 %; halt in Console on a regression and ship a
  PATCH tag. Never shrink the rollout with a lower versionCode.
- **Decision needed from the owner:** no.
- **Status:** done 2026-12-06: runbook in [CICD.md](../CICD.md#production-rollout-runbook-prod-22).

### PROD-23: Startup performance (baseline profile)
- **Class:** nice to have · **Effort:** M
- **Evidence:** INFRA-09 ☐ (P3), `app/build.gradle.kts:65` `TODO(INFRA-09)`. Compose and AndroidX ship their own
  library profiles, and `profileinstaller` is merged through AndroidX, so the app already gets part of the benefit.
  No measurement of cold start or the year-range queries (RANGE-14) exists.
- **Recommendation:** after launch, unless the closed test reports slow start; measure first with Macrobenchmark on
  the managed device, then add a baseline profile for startup and Today scrolling.
- **Decision needed from the owner:** no.

### PROD-24: In-app review and in-app update prompts
- **Class:** nice to have · **Effort:** S each
- **Evidence:** no Play Core libraries in `gradle/libs.versions.toml`. Both APIs talk to the Play Store app over IPC
  and do not need the app's INTERNET permission, but they add a Google Play dependency to an otherwise
  Google-free app and only work for Play installs.
- **Options:** A) None — Play updates apps automatically; ask for reviews in the listing/About. B) In-app review
  after a positive moment (e.g. the 7th day with a goal reached), within Play's quota. C) In-app update (flexible)
  — mostly useful when old versions break, which is unlikely for a local app.
- **Recommendation:** B after launch if ratings matter for monetization (file 05); skip C.
- **Decision needed from the owner:** yes, later — ask users for reviews in-app?

### PROD-25: Documentation and repository readiness
- **Class:** strongly recommended (small) · **Effort:** S
- **Evidence:** `docs/CICD.md` claims a Permissions declaration for `PACKAGE_USAGE_STATS` (not in Play's list, see
  PROD-06) and does not mention the Health apps declaration; ADR-0010 assumes a personal, internal-only app and says
  "Pixel 9" while the daily device is a Pixel 8 Pro; INFRA-04 ◐ (repository visibility, green hosted CI run, protected
  main, required check — the last two matter because a tag publishes to Play). REL-05 ☐ asks for merged-manifest
  evidence; the latest merged *release* manifest in `app/build/intermediates` is from 2026-11-30 04:28 and still
  `versionName 0.0.1-dev` without Health Connect or notification permissions, so it must be regenerated.
- **Recommendation:** update CICD.md/ADR-0010 when the distribution decision (PROD-01) is made; add a
  `docs/PLAY_DECLARATIONS.md` holding the Data safety answers, Health apps justifications, content rating answers and
  the merged release manifest permission list per release; finish INFRA-04.
- **Decision needed from the owner:** no.
- **Status:** partly done 2026-12-06: CICD.md and ADR-0010 no longer claim a `PACKAGE_USAGE_STATS` declaration
  (fixed 2026-12-01), now name the Pixel 8 Pro as the daily phone, link PLAY_DECLARATIONS.md and the policy URL, and
  record that the CI triggers are paused (owner decision; every workflow is `workflow_dispatch` only). REL-05 manifest
  evidence and INFRA-04 are still open; INFRA-04's "green hosted CI run / required check" waits until CI is turned
  back on.

## Owner decisions in this file

| # | Question | Recommendation |
|---|---|---|
| PROD-01 | Public production launch, or internal track only? Personal or organization account? | Decide with file 05; if public: personal account + closed test |
| PROD-03 | Keep full-history and background Health Connect reads in the first public build? | Yes, with detailed justifications; fall back to dropping history if refused |
| PROD-04 / 11 | Privacy-policy hosting and the public support email / developer name | GitHub Pages from a small public repo; a dedicated mailbox |
| PROD-05 | Rely on Android encryption + Android backup wording for health data | Yes for v1 |
| PROD-09 | Store category and listing lead (screen time vs goals) | Decide with the UX review (file 04) |
| PROD-12 | In-app delete for fitness data / all data before production | Yes, fitness data at least |
| PROD-13 | First-upload path | Save the AAB in CI before Fastlane, upload the first one by hand |
| PROD-16 | Export/import (M4 phase A) as a production prerequisite | Yes |
| PROD-17 | Languages at launch | English for the closed test; strings extracted before production |
| PROD-21 | Spare device for release/restore tests, or emulators only | A spare device if available |
| PROD-24 | In-app review prompt (later) | After launch, if ratings matter |

## Phased checklist

### Before the closed test
- [ ] PROD-01: decide public launch and account type; create the Play developer account (REL-01); start recruiting
      ≥ 12 testers (Google Group) and set up a feedback address.
- [ ] PROD-21: after 2026-12-07 and TRK-09: managed-device `MigrationTest` 1→5 and DAO tests; signed R8 release
      smoke test on an emulator/spare device (REL-08).
- [ ] PROD-04 / PROD-10 / PROD-11: hosted privacy policy (with retention/deletion and backup wording, PROD-05/12),
      link it from the Health Connect rationale screen, onboarding and a new About page with licenses, version and
      `mailto:` feedback; choose the support email.
- [ ] PROD-03: Health apps declaration with one justification per permission.
- [ ] PROD-07: Data safety form ("no data collected or shared"), content rating, target audience (adults), app
      access instructions for reviewers (how to grant Usage access; no login).
- [ ] PROD-09: rewrite short/full descriptions, icon 512×512, feature graphic 1024×500, 4–6 screenshots without
      personal data.
- [ ] PROD-13 / PROD-14: upload key + backup, GitHub `production` secrets, save the AAB before Fastlane, first manual
      upload, service account (REL-02..04), commit `Gemfile.lock`, release notes per version.
- [ ] PROD-18: TalkBack / 200 % font / dark theme pass on core journeys; PROD-19 window theme.
- [ ] PROD-25: regenerate and record the merged release manifest (REL-05); fix CICD.md/ADR-0010; INFRA-04.

### Before production
- [ ] PROD-01: 12 testers opted in for 14 consecutive days; collect feedback and changes; "Apply for production"
      (allow ~7 days).
- [ ] PROD-16: export/import (M4 phase A: DATA-01/04/05/08/09a, CUS-12) and DATA-03 restore check.
- [ ] PROD-12: delete fitness data (and optionally all data) in-app; medical disclaimer in About and listing.
- [ ] PROD-17: strings extracted to resources with plurals (translations optional).
- [ ] PROD-21: TRK-09, FIT-15, CUS-13 and goal-notification device checks recorded in TESTING.md.
- [ ] PROD-20: tablet and foldable emulator check.
- [ ] PROD-15: "Copy diagnostics" in About; review the pre-launch report from the closed track.
- [ ] PROD-22: rollout runbook; production via `promote.yml` at 10 %.

### After launch
- [ ] PROD-22: raise the rollout step by step while vitals and reviews stay healthy; answer reviews.
- [ ] PROD-02: yearly targetSdk bump before 31 August; re-submit the Health apps declaration if data types change.
- [ ] PROD-07: re-check Data safety and the policy whenever permissions change (any network feature is a new
      product decision).
- [ ] PROD-23: baseline profile if startup is slow; PROD-24 in-app review if useful; PROD-20 two-pane layouts if
      tablet installs appear; PROD-17 translations.

