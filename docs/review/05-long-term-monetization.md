# 05 — Long-term view and monetization options

- **Progress:** done (2026-12-01). Part 1 LT-01..09, Part 2 MON-00..12 + summary table, Part 3 LT-10 + decision
  points.
- **Scope:** long-term product view (LT-nn) and monetization options (MON-nn). Research and writing only; no code
  was changed. Owner constraints: no subscriptions, ideally no recurring license fees, proven indie approaches,
  usage processing stays on-device, any network/account/sync is an explicit product decision.
- **Inputs read:** AGENTS.md, docs/PROJECT_GUIDE.md, docs/PLAN.md, docs/BACKLOG.md (epics + Phase 2),
  ADR-0004 (local-only), ADR-0010 (distribution), ADR-0012 (portability), features/account.md.
- **Sources:** web research done 2026-12-01; each claim carries its URL. Claims marked **(unverified)** come from
  a single secondary source or from community reports and must be re-checked before acting on them.

## Part 1 — Long-term product view

### LT-01: Go public at all (the prerequisite for every MON item)
- **Severity / value:** high · **Effort:** M (REL-01..08 + closed test)
- **Evidence:** ADR-0010 says "Public launch only if ever wanted"; M5 targets the Play *internal* track only.
  Personal developer accounts created after 2023-11-13 need a closed test with at least 12 opted-in testers for
  14 continuous days before production access
  ([Play Console Help 14151465](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en),
  read 2026-12-01). Selling anything needs a payments profile, which once linked cannot be changed
  ([Play Console Help 7161426](https://support.google.com/googleplay/android-developer/answer/7161426?hl=en)).
- **Why it matters:** every monetization path below assumes a public listing. Today the app is a personal tool;
  going public adds support load, a privacy policy (REL-07), the Usage access declaration (REL-05) and reviews.
- **Options:** A) stay personal (no revenue, zero overhead). B) public, free, no monetization first, to learn
  whether anyone wants it. C) public with monetization from day 1.
- **Recommendation:** B, with the billing decision (MON-01/02) made before 1.0 so that early adopters are not
  surprised later by features moving behind a paywall (see the fairness rules in MON-split).
- **Decision needed from the owner:** yes — do you want a public Play listing at all, and when (after M4 or M5)?

### LT-02: Positioning — a private "quantified self" for phone, body and habits
- **Severity / value:** high · **Effort:** S (wording, listing, onboarding)
- **Evidence:** the app already combines three data sources that competitors keep apart: Usage access screen time
  (ADR-0007), Health Connect fitness (ADR-0015) and manual custom goals (ADR-0016), with one goal/tile model and an
  open export format (ADR-0012). No INTERNET permission (ADR-0004) means the Play Data safety answer can be "no data
  collected / no data shared".
- **One-line positioning (proposal):** *"Your phone time, your steps and your habits in one place, and none of it
  ever leaves your phone."*
- **Differentiators vs competitors** (competitor facts from public listings/reviews; check before publishing any
  comparison):

| App | Model (as found) | Where Taskmonium differs |
|---|---|---|
| Google Digital Wellbeing | Built-in, free, Pixel/Android One and some OEMs; has system-level app timers and bedtime | Taskmonium cannot block like a system app (ADR-0009), but keeps **long history** (Room, years not days), categories, combined goals, fitness + habits, open export. Never compete on blocking. |
| ActionDash | Free + **"ActionDash Plus", one-time ~$5 IAP** ([AndroidGuys, 2026-06](https://androidguys.com/reviews/app-reviews/actiondash-review/)); listing says usage data stays on device apart from manual backups ([APKMirror listing](https://www.apkmirror.com/?p=5908415)) | Closest competitor and **proof that a one-time unlock works in this niche**. Taskmonium adds fitness + habits and an open format; ActionDash is screen-time only. |
| StayFree | Free with paid features; cross-platform (Android, iOS, browser extensions, desktop); pricing not confirmed **(unverified)** ([App Store listing](https://apps.apple.com/app/id1631132311)) | StayFree's breadth needs an account/sync; Taskmonium's selling point is the opposite: no account, no network. |
| Loop Habit Tracker | Free, ad-free, GPLv3, Play + F-Droid ([GitHub iSoron/uhabits](https://github.com/iSoron/uhabits)) | Loop is habits only; Taskmonium ties habits to measured screen time and steps. Loop sets the expectation that basic habit tracking is free. |

- **Recommendation:** lead with "private + combined + long history + your data in an open format"; never claim
  blocking or parental control (that is where Digital Wellbeing and the paid blockers are stronger).
- **Decision needed from the owner:** yes — accept the positioning line and the "no blocking claims" rule?

### LT-03: Year 1 themes (finish 1.0, then low-risk delight)
- **Severity / value:** high · **Effort:** L in total
- **Content:** M1–M5 as planned (tracking reliability, categories/DNT, goals, **export/import Phase A**, signed
  release). Then the cheapest visible features from the Phase 2 list in BACKLOG.md: **WID** (Glance widget, today's
  total + goal rings), **WEEK** (weekly report notification), custom-goal and fitness polish, themes.
- **Why:** widgets and a weekly report are what users see every day and what reviewers screenshot; both are
  on-device. They are also natural Pro candidates (see MON-split) without taking anything away.
- **Decision needed from the owner:** no — follows PLAN.md; only confirm that WID/WEEK come right after 1.0.

### LT-04: Year 2 themes (insight and reach)
- **Severity / value:** medium · **Effort:** L
- **Content:** **Insights** computed on-device (trends, "phone time vs steps" correlations, best/worst days,
  year-in-review card that the user can share as an image — no upload); **WEAR** tile; **FOCUS** time windows
  (notification-based, ADR-0009); **NOTIF** counts (NotificationListenerService — a second sensitive access, needs
  its own Play declaration and clear opt-in); **WEB** local viewer that opens export archives in the browser with
  no upload (BACKLOG WEB epic); localization.
- **Decision needed from the owner:** yes — which two of Insights / Wear / Focus / Notification counts / Web viewer
  come first in year 2?

### LT-05: Year 3 themes (households and data ownership)
- **Severity / value:** medium · **Effort:** L–XL
- **Content:** **multi-device merge** via files (already designed: device ids and aliases in ADR-0012), optional
  **encrypted backup to a folder the user picks** (DATA-12), **family / shared-device views via exported files**
  (a parent imports a child's export — no server). Only if file-based flows prove insufficient: the Phase 2 SYNC +
  ACCT epics, which add INTERNET and change the Data safety answers (features/account.md).
- **Risk note:** real-time family monitoring is a different product (parental control) with different Play
  policies (stalkerware rules) and competitors; recommend staying out of it.
- **Decision needed from the owner:** yes — is any hosted feature (sync, web with storage) ever on the table, or is
  "files only, forever" a product promise you want to make publicly?

### LT-06: Risk — platform changes to UsageStats and special access
- **Severity / value:** high · **Effort:** S per year (watch + test each Android beta)
- **Evidence:** the whole product depends on `UsageStatsManager` raw events behind the Usage access switch
  (ADR-0007). The OS keeps raw events only a few days (USAGE_TRACKING.md), so a regression in event delivery or a
  new restriction (e.g. Android tightening "restricted settings" for sideloaded apps, already noted in ADR-0010)
  loses data permanently, not just temporarily.
- **Mitigations already in the design:** adapters isolated in `core:usagestats`, whole-day idempotent re-ingestion
  (ADR-0008), aggregated-bucket backfill planned (TRK-07).
- **Options:** A) test every Android developer preview on the reference device (cheap, proven). B) keep an
  "accuracy self-check" screen comparing with Digital Wellbeing totals (TRK-09-style) so users report drift early.
- **Recommendation:** A now; B with 1.0. Monetization should never depend on a single fragile API (e.g. do not make
  the *only* Pro value something that a platform change can remove overnight).
- **Decision needed from the owner:** no.

### LT-07: Risk — Play policy and distribution rules
- **Severity / value:** high · **Effort:** M
- **Evidence:**
  - Sensitive permissions must serve a core feature with a declaration in Play Console; undeclared or deceptive
    use can lead to suspension ([Play Console Help 16909972](https://support.google.com/googleplay/android-developer/answer/16909972),
    [10158779](https://support.google.com/googleplay/android-developer/answer/10158779?hl=en)). I did not find a
    current Play page specific to `PACKAGE_USAGE_STATS` **(unverified — check the Permissions Declaration form in
    Play Console before REL-05)**. `QUERY_ALL_PACKAGES`/`<queries>` use must also match the declaration.
  - **Android developer verification:** app registration is enforced for users in Brazil, Indonesia, Singapore and
    Thailand from 2026-09-30 and planned globally in 2027; F-Droid publicly opposes it and has no confirmed
    exemption ([The Hacker News, 2026-06](https://thehackernews.com/2026/06/google-sets-sept-30-deadline-for.html),
    [F-Droid open letter, 2026-02-24](https://f-droid.org/uk/2026/02/24/open-letter-opposing-developer-verification.html),
    [Android Authority timeline](https://www.androidauthority.com/android-sideloading-changes-timeline-3679204/)).
    Consequence: sideload/F-Droid as an *alternative paid channel* is getting weaker; Play is the main channel.
  - **Fees changed in 2026** (see MON-01 for numbers): a small developer now pays about 15% in total on Play
    Billing either way, so fees are not a reason to avoid Play.
- **Recommendation:** register as a verified developer when publishing on Play (it is required anyway); keep a
  Play-independent copy of the user's data (export) so a policy problem never strands users' history.
- **Decision needed from the owner:** no — but REL-05 must include the Usage access declaration text.

### LT-08: Risk — competition and "Google does it for free"
- **Severity / value:** medium · **Effort:** —
- **Evidence:** Digital Wellbeing is pre-installed on many phones; ActionDash already sells a one-time Plus unlock in
  the same niche (LT-02); Loop sets the expectation that habit tracking is free.
- **Implication:** a paid-upfront screen-time app will struggle against free built-ins. The defensible value is the
  combination (screen + body + habits), long history, open data and trust. Price low, keep the free tier genuinely
  useful, and earn reviews.
- **Decision needed from the owner:** no.

### LT-09: What must stay true (product invariants, to publish in the listing and privacy policy)
- **Severity / value:** high · **Effort:** S
- **Proposal — the "Taskmonium promises":**
  1. Usage, fitness and habit data are processed and stored **on the device only**. No analytics, no crash SDK,
     no ads SDK, no tracking (ADR-0004).
  2. **No account is ever required** for tracking, goals, export or restore (features/account.md principle 1).
  3. **Your data is always exportable in an open format, for free** — export is never a paid feature (ADR-0012).
     Holding history hostage would break trust and probably the "no data collected" story's spirit.
  4. **No subscriptions.** Anything bought is owned for life on that Google account.
  5. **Nothing that is free today is moved behind a paywall later** (grandfathering rule; see MON-split).
  6. Any network feature is **opt-in, separate and documented**, with its own ADR and Data safety update.
- **Why:** these promises are the differentiator (LT-02) and also limit the risk of a Simple-Mobile-Tools-style
  backlash, where a sale led to ads and previously-free features behind subscriptions and users moved to the
  Fossify fork ([Android Authority](https://www.androidauthority.com/simple-mobile-tools-acquisition-3391041/),
  [Liliputing on Fossify](https://liliputing.com/fossify-apps-pick-up-where-simple-mobile-tools-left-off-free-and-open-source-suite-of-android-apps/)).
- **Decision needed from the owner:** yes — accept these six promises as public commitments (they constrain every
  future monetization choice)?

## Part 2 — Monetization options

### MON-00: Ground facts that apply to every option
- **Severity / value:** high · **Effort:** —
- **Play fees (2026).** Since 2026-06-30 in the US, EEA and UK (Australia/Japan from 2026-09-30) Google splits the
  fee into a **service fee of 10% on the first USD 1M of annual earnings** plus a **5% billing fee** when Play
  Billing is used, i.e. about **15% total** for an indie developer
  ([Android Developers Blog, 2026-06 "Play expanded billing"](https://android-developers.googleblog.com/2026/06/play-expanded-billing.html),
  [Play Console Help 112622](https://support.google.com/googleplay/android-developer/answer/112622?hl=en),
  [Apps Experience Program](https://google.play/business/programs/appsexperience/), all read 2026-12-01). The
  Apps Experience page states the 10% on the first USD 1M applies regardless of program status and covers "paid
  apps … in-app purchases". In the rest of the world, the older **15% tier on the first USD 1M** applies until the
  global rollout (Help 112622). Net: **plan with ~85% of the gross price** (before VAT, which Google collects and
  remits in most markets). The help page's table extraction was partly garbled — **re-check the exact rows in
  Play Console before pricing**.
- **What must go through Play Billing.** Play's Payments policy requires Play Billing for "any app functionality,
  digital content or goods"; apps "may not lead users to a payment method other than Google Play's billing system"
  via "in-app webviews, buttons, links, messaging, advertisements, or other calls to action", except **tax-exempt
  donations** and enrolled external-link/alternative-billing programs
  ([Play Payments policy, Help 9858738](https://support.google.com/googleplay/android-developer/answer/9858738?hl=en),
  read 2026-12-01). A Play notice to AnkiDroid applied the same rule: non-tax-exempt donation links must be removed
  or moved to Play Billing ([AnkiDroid group thread](https://groups.google.com/g/anki-android/c/eP4nJMMuzvc/m/_c319Z_wBwAJ)).
  **Consequence:** in the Play build, a "Buy me a coffee"/Ko-fi/PayPal/GitHub Sponsors link is **not allowed**; a
  tip jar must be Play IAP. Links are fine on the website, the GitHub README and an F-Droid build.
- **Play Billing Library and the INTERNET permission (important for ADR-0004).**
  - The library talks to the **Play Store app via IPC (AIDL)**; the Play Store does the network work. Since
    version 1.0 it embeds `com.android.vending.BILLING` in its own manifest
    ([Billing release notes](https://developer.android.com/google/play/billing/release-notes)).
  - Since **PBL 6.0.0**, its manifest also adds **`ACCESS_NETWORK_STATE`** (Play SDK Index lists it as "Recently
    added (in version 6.0.0)", [Play SDK Index](https://play.google.com/sdks/details/com-android-billingclient-billing))
    and, per developer reports, **`INTERNET`** — merged silently into the app's manifest
    ([r/androiddev PSA, 2024-07-16](https://lr.eu.psf.lt/r/androiddev/comments/1e4ctxd/psa_play_billing_library_v6_silently_adds_the/ldf1exo/?context=3);
    a third-party migration guide for PBL 6.2.1 also lists `android.permission.INTERNET`,
    [AirNativeExtensions](https://docs.airnativeextensions.com/docs/inappbilling/migration-v15.4)). The official
    release notes do not mention it. Current version: **PBL 9.1.0 (2026-06-18)**.
  - **Can it be removed?** Technically yes, with `<uses-permission android:name="android.permission.INTERNET"
    tools:node="remove"/>`. A commenter in the same thread says the permission "is not actually required to work
    properly"; Google does not document that. **Unverified** — must be tested on a device (purchase, restore,
    pending purchase, refund) with the merged manifest checked in `build/intermediates/merged_manifests/`.
  - **Bottom line:** adding Play Billing in the default way **adds INTERNET (and network state) to the manifest**,
    even though the app's own code never opens a socket. Options: (a) strip it with `tools:node="remove"` and test;
    (b) accept it, keep "no data collected" in Data safety (that form is about data, not permissions), and add a
    CI check that no other dependency uses the network; (c) avoid billing code entirely (paid-upfront app, MON-02,
    or a paid key app, MON-03), which keeps the manifest INTERNET-free with no doubt.
- **Selling requires a payments profile** (once linked to the Play Console account it cannot be changed —
  [Help 7161426](https://support.google.com/googleplay/android-developer/answer/7161426?hl=en)), a public address
  for a personal seller (check current Play rules for your country), tax setup, and a refund policy (Play allows
  refunds within 48 h automatically).
- **Decision needed from the owner:** yes — is "INTERNET in the manifest but never used, enforced by a CI check"
  acceptable, or must the merged manifest stay INTERNET-free (which rules out MON-01 unless the strip test passes)?

**How to read the revenue ranges below.** They are rough planning numbers, not forecasts. The model is
*installs × conversion × price × ~0.85*. Reference points: freemium apps convert a median ~2% of users to paid
(RevenueCat 2026 benchmark, subscription-oriented: 2.1% day-35 for freemium vs 10.7% for hard paywalls,
[RevenueCat](https://www.revenuecat.com/blog/growth/subscription-app-trends-benchmarks-2026.md); Adapty reports
2.18% median, [Adapty](https://adapty.io/blog/freemium-to-premium-conversion-techniques)). Both are vendor blogs
with an interest in subscriptions; one-time unlocks in utility apps are commonly said to convert 1–5% — **no hard
public benchmark found**. A niche, unpromoted indie utility typically sees hundreds to low thousands of installs in
year 1; ten thousand+ needs press, Reddit/XDA coverage or good Play search ranking. Example: 5,000 installs × 2% ×
USD 4.99 × 0.85 ≈ **USD 425/year**; 50,000 installs ≈ **USD 4,000/year**.

### MON-01: Free app + one-time "Pro" unlock via Play Billing (non-consumable IAP)
- **Severity / value:** high · **Effort:** M (billing client, purchase/restore/acknowledge, entitlement cache in
  DataStore, paywall screen, tests with Play's test cards; ~1–2 weeks)
- **How it works:** one non-consumable product (`pro_lifetime`). The app checks `queryPurchasesAsync` on start
  and caches the entitlement locally, so Pro keeps working offline. Purchases follow the Google account to new
  phones and **Family Library** can be enabled for IAPs (check that option in Play Console).
- **Proven examples:** **ActionDash Plus**, a one-time ~USD 5 IAP in the same niche
  ([AndroidGuys, 2026-06](https://androidguys.com/reviews/app-reviews/actiondash-review/); AlternativeTo lists it
  as "Freemium (Pay once)"); Solid Explorer (trial then one-time unlock, ~USD 3, **(unverified price)**,
  [Android Authority](https://www.androidauthority.com/best-premium-apps-android-999113/)); Nova Launcher Prime
  (historically USD 4.99 one-time; recent reports of pricing-model change **(unverified)**,
  [Android Authority](https://www.androidauthority.com/nova-lifetime-deal-before-it-ends-3641474/)).
- **Revenue (honest range):** USD 100–1,000/year at 1–10k installs; USD 2–10k/year at 50–200k installs. Usually
  the highest-earning option that respects the owner's constraints.
- **Privacy / INTERNET:** the library adds INTERNET + ACCESS_NETWORK_STATE to the merged manifest (MON-00). No
  data leaves the app through *our* code; Data safety can still say "no data collected" (purchase data is handled
  by Google Play, which Data safety treats as Play's processing — **confirm in the form's guidance**).
- **Play policy:** fully compliant; standard path. Requires payments profile and the fees in MON-00.
- **Fit with constraints:** no subscription ✔, no license fee (PBL is free; no RevenueCat etc. needed) ✔, proven ✔.
  Only friction: the manifest permission.
- **Recommendation:** primary path, *if* MON-00's INTERNET question is answered "acceptable" or the strip test
  passes.
- **Decision needed from the owner:** yes — adopt a free + one-time Pro model on Play?

### MON-02: Paid upfront app (no free version)
- **Severity / value:** medium · **Effort:** S (set a price; no code)
- **How it works:** the app costs e.g. USD 2.99–4.99 on Play. No billing code; Play handles purchase, refunds and
  re-downloads. Optional Play License Verification is not needed (piracy accepted as a cost).
- **Proven examples:** Tasker (~USD 3.49, [Android Authority](https://www.androidauthority.com/best-premium-apps-android-999113/));
  many classic indie tools. Fewer new apps choose it because paid listings get far fewer installs.
- **Revenue:** typically lower than freemium for an unknown app — few people pay for an app they cannot try,
  especially when Digital Wellbeing is free (LT-08). Rough: USD 50–500/year until the app has reputation.
- **Privacy / INTERNET:** best possible: **no billing library, manifest stays INTERNET-free**.
- **Play policy:** simple. Note: Play lets a paid app become free, but an app published as free can never be
  made paid (and a paid app made free cannot go back), so this choice is one-way **(re-check the current rule in
  Play Console help)**. This also means the *main* app should be published free in MON-01/MON-03.
- **Fit:** ✔ all constraints, but weakest reach; conflicts with "useful free tier" fairness.
- **Decision needed from the owner:** yes — consider paid-upfront only if the INTERNET-free manifest is
  non-negotiable and MON-03 is judged too awkward?

### MON-03: Free app + separate paid "Pro key" app (unlocker pattern)
- **Severity / value:** medium · **Effort:** S–M (tiny key app, signature check, `<queries>` entry, store listing)
- **How it works:** publish a second, paid app (e.g. `com.vkoukoutsas.taskmonium.pro`) with no UI beyond "Pro is
  active". The main app checks that the key package is installed **and signed with the same certificate**
  (`PackageManager.checkSignatures` → `SIGNATURE_MATCH`). Both apps must use the **same Play app signing key**
  (Play Console lets a new app reuse another app's signing key — **verify during REL-01**).
- **Proven examples:** **Sleep as Android Unlock** (`com.urbandroid.sleep.full.key`), a separate paid lifetime key
  that unlocks the free app and is shareable via Family Library
  ([AppWisp listing](https://appwisp.com/app/android/com.urbandroid.sleep.full.key),
  [Sleep as Android group](https://groups.google.com/g/sleep-as-an-droid/c/Mlou63sw-9U)); Nova Launcher Prime and
  Poweramp used the same pattern historically. Implementation pattern on Stack Overflow
  ([check if paid app was installed](https://kiwix.lema.org/stackoverflow.com_en_all_2023-11/questions/29613303/check-if-paid-app-was-installed)).
- **Revenue:** similar to MON-01 or slightly lower (an extra store hop loses some buyers; no in-app purchase sheet).
- **Privacy / INTERNET:** **no billing library anywhere, manifest stays INTERNET-free.** Only needs a `<queries>`
  `<package>` entry for the key app.
- **Play policy:** allowed and long-established; the key app must have some description/function and must not be
  "spam" — keep a real listing. Easy to pirate (sharing the key APK); accept it like most indies do.
- **Fit:** ✔ no subscription, ✔ no fee, ✔ proven, ✔ keeps ADR-0004 literally true. Downsides: two listings to
  maintain, two closed tests if the account is personal (LT-01, **verify whether the 12-tester rule applies per
  app**), slightly clunky UX.
- **Recommendation:** the **fallback** for MON-01 if the owner wants a literally INTERNET-free manifest.
- **Decision needed from the owner:** yes — if INTERNET in the manifest is unacceptable, use a key app instead of
  in-app billing?

### MON-04: Supporter tiers / "pay what you want" / tip jar via Play IAP
- **Severity / value:** medium · **Effort:** S on top of MON-01 (more products, one screen); M on its own
- **How it works:** three one-time products that **all unlock the same Pro** — e.g. "Pro" USD 3.99,
  "Pro + supporter" USD 7.99, "Pro + patron" USD 14.99 — plus optional **consumable** "tip" products (USD 1.99 /
  4.99) for people who already own Pro. Supporters get only a thank-you (badge, name in a credits screen if they
  want, an extra icon or theme). With MON-03 the same can be done with two or three key apps at different prices,
  but that is clumsy.
- **Proven examples:** the "tip jar" pattern is common in indie apps on both stores; Podcast Addict and many
  open-source apps on Play sell "donation" IAPs that remove ads or just say thanks **(examples from general
  knowledge — verify current listings before citing them publicly)**.
- **Revenue:** adds roughly 10–30% on top of MON-01 in indie reports **(unverified, anecdotal)**; mostly from the
  most engaged users.
- **Privacy / INTERNET:** same as MON-01.
- **Play policy:** tips/donations that are not tax-exempt **must** use Play Billing in the Play build (MON-00).
  Do not call them "donations" if they are not tax-exempt; "support the developer" / "tip" via IAP is the usual
  wording. Consumables must be consumed (`consumeAsync`).
- **Fit:** ✔ all constraints. Keeps pricing fair: the base Pro stays cheap, generosity is optional.
- **Recommendation:** combine with MON-01 at launch (cheap to add), not as a standalone model.
- **Decision needed from the owner:** yes — offer supporter tiers next to the base Pro price?

### MON-05: Open source + F-Droid + external donations (GitHub Sponsors, Ko-fi, Liberapay)
- **Severity / value:** medium (trust) / low (revenue) · **Effort:** M (licence choice, repo cleanup, F-Droid
  metadata, reproducible build, a flavor without any proprietary dependency)
- **How it works:** publish the source (e.g. GPLv3 like Loop, or Apache-2.0), list on F-Droid/IzzyOnDroid, and
  accept donations through GitHub Sponsors (no GitHub fee on sponsorships from personal accounts, up to 6% from
  organization accounts — [GitHub Docs](https://docs.github.com/en/enterprise-cloud@latest/sponsors/sponsoring-open-source-contributors/about-sponsorships-fees-and-taxes)),
  Liberapay (non-profit, funded by donations) or Ko-fi (no fee on one-off donations on the free plan — **verify**).
  Donation links may appear in the F-Droid build and website but **not** in the Play build (MON-00).
- **Proven examples:** Loop Habit Tracker (GPLv3, Play + F-Droid, free and ad-free,
  [GitHub](https://github.com/iSoron/uhabits)); Fossify apps (free, GitHub/F-Droid/Play,
  [Liliputing](https://liliputing.com/fossify-apps-pick-up-where-simple-mobile-tools-left-off-free-and-open-source-suite-of-android-apps/));
  AnkiDroid (donations; had to change its Play donation flow, MON-00).
- **Revenue:** usually low — tens to a few hundred USD/month only for well-known projects; for a new niche app
  expect USD 0–50/month.
- **Privacy / INTERNET:** excellent; open source *proves* the privacy promise (LT-09), which is a real marketing
  asset for a usage tracker that needs Usage access.
- **Play / distribution policy:** an F-Droid build must exclude the proprietary Play Billing Library (use a
  product flavor; F-Droid flags non-free dependencies). Health Connect client is also a Google library — check
  whether F-Droid accepts it **(unverified)**. Risk: Android developer verification (LT-07) may weaken F-Droid
  from 2027. Open source also lets anyone build Pro for free; that is accepted in this model (Pro on Play is then
  "convenience + support", like several open-source Play apps).
- **Fit:** ✔ no subscriptions, ✔ no license fees, ✔ proven; but it is a **trust/reach strategy, not an income
  strategy**, and the owner may not want to publish the code.
- **Decision needed from the owner:** yes — open-source the app (and if so, which licence), or keep it closed?

### MON-06: Ads (AdMob or similar) — not recommended
- **Severity / value:** low · **Effort:** M
- **How it works:** banner/interstitial/rewarded ads via an ads SDK, often with a paid "remove ads".
- **Proven examples:** very common, including in this niche (and the backlash after Simple Mobile Tools' sale was
  largely about ads and trackers being added,
  [Android Authority](https://www.androidauthority.com/simple-mobile-tools-acquisition-3391041/)).
- **Revenue:** low for a utility with short sessions: typically cents to a few USD per 1,000 daily users per day
  **(order of magnitude, varies by country)**.
- **Privacy / INTERNET:** **requires INTERNET**, the Advertising ID, and changes Data safety to "data collected and
  shared with third parties"; user consent (UMP/GDPR) needed. Directly contradicts ADR-0004 and LT-09. Also absurd
  UX for a screen-time app (ads increase screen time).
- **Fit:** ✘ privacy, ✘ product message.
- **Recommendation:** reject explicitly and say so in the listing ("no ads, ever").
- **Decision needed from the owner:** yes — confirm "no ads, ever" as a public promise?

### MON-07: Affiliate links and partnerships — not recommended (except unpaid ones)
- **Severity / value:** low · **Effort:** S–M
- **How it works:** referral links to e.g. fitness gear, focus books, other apps; or sponsorship by a
  wellbeing/health brand.
- **Revenue:** negligible at indie scale; sponsorships need large audiences.
- **Privacy / Play:** links that open a browser do not need INTERNET in the app, but tracked affiliate links
  share a click with third parties, and recommending products inside a wellbeing app erodes trust. Paid
  promotion inside the app may also need ad disclosures in the Play listing ("Contains ads") **(verify)**.
- **Acceptable variant:** unpaid cross-promotion with other privacy-first indie apps (e.g. a "Friends" list on
  the website), which costs nothing and builds goodwill.
- **Decision needed from the owner:** no — recommend not pursuing beyond unpaid mentions.

### MON-08: B2B, education and family licensing — later, opportunistic only
- **Severity / value:** low now · **Effort:** L (managed configs, bulk licences, invoicing, support)
- **How it works:** schools, digital-wellbeing coaches, therapists or employers buy licences in bulk; or a
  "family" pack. On Android this would mean **Managed Google Play** (private apps or volume purchasing) and
  possibly managed configurations; or simply selling Play promo codes / gift of the Pro key.
- **Proven examples:** exist mainly for MDM-integrated productivity apps; indie wellbeing apps rarely make money
  this way **(no solid public example found)**.
- **Privacy:** an employer/school context invites monitoring requests ("show me the student's usage"), which
  clashes with LT-09 and with Play's stalkerware/monitoring rules. A coach or therapist flow that works by the
  user *choosing* to share an export file (ADR-0012) stays compatible.
- **Family:** the cheapest proven "family" option is **Play Family Library** for the one-time Pro (MON-01) or the
  key app (MON-03) — free to offer, no new code.
- **Decision needed from the owner:** yes — enable Family Library for Pro (recommended), and park B2B until there
  are inbound requests?

### MON-09: Google Play Pass — opportunistic
- **Severity / value:** low · **Effort:** S if invited
- **How it works:** Play Pass subscribers get the app's paid content free; Google pays the developer a royalty
  based on engagement. The developer pays no fee. Access is **invitation-only**, with an "express interest" form
  ([RevenueCat docs on Play Pass](https://www.revenuecat.com/docs/google-play-pass)); no public royalty formula.
- **Revenue:** unknown/variable; reports from indie games range widely **(unverified)**.
- **Fit:** the *user* pays a subscription to Google, not to Taskmonium; owner pays nothing. Compatible with
  MON-01/02/03 (Play Pass requires the app to have paid content and no ads). Does not change the manifest.
- **Decision needed from the owner:** no — submit the interest form after 1.0 if there is a public listing.

### MON-10: Other stores (Samsung Galaxy Store, Amazon, Huawei, itch.io, own website APK)
- **Severity / value:** low · **Effort:** M per store
- **Facts:** the **Amazon Appstore stopped supporting Android phones on 2025-08-20**; it remains only on Fire
  devices, and new Android app submissions closed on 2025-02-20
  ([Amazon developer blog, 2025-02](https://developer.amazon.com/apps-and-games/blogs/2025/02/upcoming-changes-to-amazon-appstore-for-android-devices-and-coins-program),
  [TechCrunch](https://techcrunch.com/2025/02/20/amazon-is-shutting-down-its-app-store-on-android/)). Fire tablets
  lack Health Connect and Usage access behaves differently, so Amazon is not relevant. Samsung Galaxy Store has
  its own IAP SDK (another billing integration; likely also network-dependent **(unverified)**) and a small
  audience for paid utilities. Selling APKs directly (website, itch.io, Gumroad) works with any payment provider
  and no Play fee, but faces Android developer verification from 2026-09/2027 (LT-07) and "restricted settings"
  friction for sideloaded apps that need special access (ADR-0010).
- **Recommendation:** Play only for paid; optionally F-Droid (free build) if MON-05 is chosen.
- **Decision needed from the owner:** no.

### MON-11: Free vs Pro feature split (applies to MON-01 or MON-03)
- **Severity / value:** high · **Effort:** S to decide, M to gate (one `ProEntitlement` flow in `core:data` /
  `core:datastore`, checked by features; keep gating out of `core:usagestats` and ingestion)
- **Principle:** *Free = everything you need to see, understand and own your data. Pro = comfort, depth and
  extras.* Ingestion and history are never gated, so a user who buys Pro later sees their full past at once
  (which is also the best sales argument).

| Area | Free forever | Pro (one-time) |
|---|---|---|
| Screen time | All tracking, **full history (no time cap)**, all ranges, app detail, categories, do-not-track | — |
| Goals & limits | Screen-time, fitness and custom goals with notifications, **up to 3 active goals in total** *(option B: unlimited)* | Unlimited active goals, advanced schedules (weekday/weekend targets), reminder actions on more goals |
| Fitness | Steps, walks, rides from Health Connect, daily view | Long-range fitness charts, phone-vs-steps comparisons |
| Custom goals / habits | Check-offs, amounts, one-off tasks (within the free goal count) | Streak/insight views, archive analytics |
| Insights (LT-04) | Weekly total and change vs last week on the dashboard | Weekly report notification (WEEK), trends, best/worst days, year-in-review image |
| Widgets / Wear (LT-03/04) | One basic widget (today's total) | All widget styles and sizes, goal-ring widget, Wear tile |
| Data | **Manual export, import and restore in the open format** (LT-09 promise 3), OS backup | Automated mirror folder (DATA-07), encrypted archives (DATA-12), multi-device merge and aliases |
| Look & feel | Light/dark, dynamic colour | Extra themes, custom icon, supporter badge |

- **Things never to gate:** export/restore, history length, accuracy fixes, privacy controls (DNT), accessibility,
  onboarding help. Never show a paywall inside the Usage-access flow.
- **Open question on goal limits:** "3 active goals free" is the classic lever (it creates a clear upgrade
  moment) but feels stingy next to Loop (free, unlimited habits). Option B: unlimited goals free, Pro only for
  insights/widgets/automation — fairer, likely converts less.
- **Decision needed from the owner:** yes — accept this split, and choose "3 free goals" (A) or "unlimited free
  goals" (B)? Is the automated mirror folder Pro (convenience) or free (safety)?

### MON-12: Pricing, regional pricing and fairness rules
- **Severity / value:** high · **Effort:** S
- **Price points (proposal):** Pro **USD 4.99** (in line with ActionDash Plus ~USD 5, LT-02); **launch price USD
  2.99** for the first months (Play supports scheduled sales on one-time products); supporter tiers USD 9.99 and
  19.99 (MON-04). Paid-upfront variant (MON-02): USD 2.99.
- **Regional pricing:** set the USD/EUR price and let Play Console convert to local currencies, then lower
  manually in low-purchasing-power markets (India, Brazil, Indonesia, Turkey…) to roughly 30–50% of the US price;
  Play's minimum local prices apply **(check the current minimums in Play Console)**. Re-check after currency
  swings once a year.
- **Fairness rules (publish them in the FAQ):**
  1. **Grandfathering:** whatever was free in a released version stays free for everybody (LT-09 promise 5). If a
     split must change later, only *new* features go to Pro.
  2. **One paywall screen, no nags:** at most a small "Pro" chip on gated items and one Pro page in Settings; no
     pop-ups on launch, no countdown timers, no fake discounts.
  3. **Try before you buy, offline:** a one-time 7-day local Pro trial (stored in DataStore; easy to reset by
     reinstalling — accepted) or a permanent "preview" of Pro screens with sample data.
  4. **Lifetime means lifetime:** Pro bought once covers all future Pro features of this app, no "Pro 2".
  5. **Hardship / education:** hand out Play promo codes on request (Play offers a quarterly promo-code allowance
     for one-time products **(verify current quota)**).
  6. **Refunds without argument** within Play's window, and Family Library on.
  7. **Transparency:** a short "how Taskmonium makes money" page (one-time Pro, no ads, no data sales).
- **Decision needed from the owner:** yes — confirm USD 4.99 (launch 2.99), supporter tiers, and the seven
  fairness rules?

### Summary table of the options

| ID | Option | Revenue (indie, rough) | Effort | INTERNET in manifest | Play policy | Fits constraints |
|---|---|---|---|---|---|---|
| MON-01 | Free + one-time Pro IAP | best: USD 100–1k/yr small, 2–10k/yr at 50–200k installs | M | **yes, added by PBL ≥ 6** (strip = untested) | standard | ✔ |
| MON-02 | Paid upfront | low until known | S | no | simple, one-way choice | ✔ but weak reach |
| MON-03 | Free + paid key app | ≈ MON-01, slightly lower | S–M | **no** | allowed, two listings | ✔ |
| MON-04 | Supporter tiers / tips via IAP | +10–30% on MON-01 (anecdotal) | S | as MON-01 | must use Play Billing | ✔ |
| MON-05 | Open source + F-Droid + donations | USD 0–50/month | M | no | no donation links in Play build | ✔ (trust, not income) |
| MON-06 | Ads | low | M | yes + data sharing | consent, Data safety | ✘ |
| MON-07 | Affiliate / sponsorship | negligible | S–M | no | disclosures | ✘ (trust) |
| MON-08 | B2B / education / family | low, later | L | depends | monitoring rules | partial (Family Library ✔) |
| MON-09 | Play Pass | unknown | S | no | invitation-only | ✔ |
| MON-10 | Other stores / direct APK | low | M | depends | verification from 2026–27 | ✘ for now |

## Part 3 — Recommendation

### LT-10: Recommended combinable paths
- **Severity / value:** high · **Effort:** M in total, after 1.0
- **Path A — "Fair Pro" (main recommendation):** free app on Play with the generous free tier of MON-11, one-time
  Pro at USD 4.99 (MON-01) with supporter tiers (MON-04), Family Library on, the fairness rules of MON-12 and the
  public promises of LT-09. Expected: modest but real income (hundreds to low thousands USD/year at realistic
  install counts) for ~2 weeks of work. **Variant A′:** same, but via a **paid key app (MON-03)** if the
  manifest must stay INTERNET-free — same split, same prices, no billing library.
- **Path B — "Open and trusted" (add-on to A, optional):** open-source the app (MON-05) with a Play build that
  contains billing and an F-Droid/GitHub build without it; donation links only outside the Play build. Raises
  trust (important for an app that asks for Usage access) and reach in privacy communities; small extra income.
  Costs: repo hygiene, flavor split, and Pro is buildable for free by anyone.
- **Path C — "Opportunistic extras" (no-cost add-ons):** Play Pass interest form (MON-09) after 1.0; hardship/
  education promo codes; unpaid cross-promotion with privacy-first indie apps (MON-07 variant). Explicitly
  **reject** ads (MON-06), paid affiliates (MON-07), alternative stores for now (MON-10) and subscriptions.
- **Sequencing:** (1) finish M1–M5 and decide LT-01; (2) decide the INTERNET question (MON-00) — run a 1-day
  spike in a throwaway branch: add PBL 9.x, strip INTERNET with `tools:node="remove"`, test purchase/restore with
  a licence tester on a **disposable device** (not the owner's daily phone; the TRK-09 freeze applies until
  2026-12-07 for instrumentation); (3) build the entitlement layer and the Pro gates for features that ship
  *after* the split is published (WID, WEEK, insights), so nothing free is ever taken away; (4) public launch with
  launch pricing; (5) revisit after 6 months with real conversion numbers from Play Console.
- **Decision needed from the owner:** yes — choose Path A or A′, and whether to add B and C.

### Decision points for the owner (in order)

| # | Decision | Options | Recommendation | Ref |
|---|---|---|---|---|
| 1 | Go public on Play at all, and when | stay personal / public free first / public with Pro | public after M5, Pro decided before 1.0 | LT-01 |
| 2 | Public privacy promises | accept all six / edit | accept | LT-09 |
| 3 | INTERNET permission added by Play Billing | accept unused + CI check / must be absent | test the strip; if it fails choose A′ (key app) | MON-00 |
| 4 | Revenue model | Pro IAP / key app / paid upfront / donations only | Pro IAP (or key app) | MON-01..05 |
| 5 | Free vs Pro split | split A (3 free goals) / split B (unlimited goals) | B if trust matters most, A if income matters most | MON-11 |
| 6 | Price | USD 3.99 / 4.99 / 6.99, launch discount, supporter tiers | 4.99, launch 2.99, tiers 9.99/19.99 | MON-12 |
| 7 | Open source | closed / GPLv3 / Apache-2.0 | owner's preference; GPLv3 if yes | MON-05 |
| 8 | Hosted features ever (sync, accounts) | never (promise) / maybe later | "files only" for at least the first 2 years | LT-05 |
| 9 | Year-2 focus | Insights / Wear / Focus / Notification counts / Web viewer | Insights + Web viewer (both strengthen the data story and Pro) | LT-04 |
