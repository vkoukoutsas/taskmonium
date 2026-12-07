# Changelog

What changed for people using Taskmonium, newest first. Versions follow `MAJOR.MINOR.PATCH`
(`versionCode = MAJOR*1_000_000 + MINOR*1_000 + PATCH`, see [docs/CICD.md](docs/CICD.md)). For each release, copy
a short version (500 characters at most) to `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` for
Play's "What's new". IDs refer to [docs/BACKLOG.md](docs/BACKLOG.md) and [docs/review/](docs/review/README.md).

## Unreleased

- **Fitness on Screen time:** today's steps and active time show next to screen time; tap to open Fitness (FIT-18).
- **New app icon:** a goal ring with a check, also as a themed icon on Android 13+ (DES-03).
- **Log from Quick Settings:** add the "Log goal" tile to log a step of your next personal goal without opening
  the app (CUS-14).
- **Lighter refresh on Android 15+:** usage is read with the system's event filter, so less data is copied each
  refresh (TRK-08).
- **Health in backups:** Export backup also includes health records and sleep; cycle tracking and sexual activity
  never leave the phone (HCD-16).
- **Fitness in backups:** Export backup now includes your steps and activity sessions, and importing your own backup
  brings them back (FIT-16).
- **Faster limit alerts:** while an app with a limit is open, the 80 % and 100 % notifications arrive close to the
  moment instead of up to 15 minutes later (GOAL-06b).
- **Month calendar:** a daily goal's History card can show a month at a time, one dot per day reached, missed or
  not counted (CUS-11).
- **Achievements on each goal:** the goal editor shows that goal's badges with the dates earned and how many more
  completions until the next one (ACH-04).
- **Since you last looked:** the main goal ring on the Goals tab highlights what was added since you last left the tab
  ("+1,200") (GOAL-17).
- **Other phones:** after importing another phone's export, Today shows chips to see this phone, all devices or
  one imported phone; App detail follows the choice. Goals still count this phone only (DATA-10).
- **Keep history:** Settings › Tracking lets you keep screen-time history forever (default), for 1 year or for
  90 days; older days are deleted after asking (DATA-02).
- **Hide an activity:** open a ride and hide it from totals and goals, for example one that is wrong in Health
  Connect. The Fitness tab lists hidden rides so you can show them again (FIT-19).
- **Unlocks:** the usage header counts how often you unlocked the phone in the chosen period, from this version on
  (TRK-06).
- **Categories at a glance:** Today and Categories show a bar of time per category for the chosen period
  (DES-05, CAT-04, TODAY-05).
- **Usage access warning:** if usage access is turned off in system Settings, the app tells you when you come back,
  with a button to turn it on again (UI-03).
- **Backups respect apps you stopped tracking:** exports leave out anything you asked not to keep and include the
  daily totals you kept; importing an older backup never brings back detail of those apps (DNT-09).

- **Other:** time kept for apps you stopped tracking shows as one "Other" row on Today, with each app's time when
  you open it. It counts in day, week, month and year totals and in total screen-time goals, not in app or category
  goals. In 24 h and 48 h it shows apart, as an estimate from whole days (DNT-08, DNT-10).

- **Stop tracking an app:** from an app's ⋮ menu, choose to keep only its time per day or to erase it and store
  nothing more. Sessions, opens, its category and its own goals are deleted. Settings › Not tracked apps lists these
  apps, with Track again (from now on) and Erase (DNT-03, DNT-06).
- **Backups keep your progress:** exports now include each goal's day-by-day results, your achievements and your
  goal groups, and importing brings them back without celebrating them again or duplicating ones you already have
  (ACH-06).
- **Streaks:** a goal's editor (and a personal goal's log sheet) shows its streak, best streak, how often it was
  reached and its last 14 days or weeks. Paused days, days it doesn't run and days without data don't break a streak.
  3, 7, 14, 30 and 100 in a row earn achievements (GOAL-03, CUS-11, ACH-05).
- **Achievements (groundwork):** the app now earns achievements from your goal history: milestones for how often
  each goal was reached or a limit kept (1, 5, 10 ... times), perfect days, weeks and months per area, category, goal
  group and in total, and runs of perfect days. They are kept even if the goal is deleted, and earned from your history
  too. The database is upgraded once, history is kept (schema 12, ACH-01, ACH-02, ACH-03, ACH-07).
- Goals › ⋮ › **Achievements** lists what you earned, newest first, and which goals are closest to their next
  milestone ("2 more for 10"). New achievements are celebrated once: on Goals with "See", or with a notification on
  the new "Achievements" channel (listed in Settings › Notifications) (ACH-04).
- Goals › ⋮ › **Goal groups**: put goals from any area together ("Morning routine"); each group earns its own perfect
  days, weeks and months (ACH-07).
- **Goals on some days:** weekly, monthly and yearly goals can count days or weeks instead of the whole period:
  "8,000 steps on 5 days a week", "under 2 h on 5 of 7 days", "the gym twice a week, in 3 weeks a month". The tile
  shows "3 of 5 days · 4 days left", "Done: 5 of 5 days" or "No longer possible this week"; reminders are about
  today. Goals can also be **each year**. Works for combined goals too, and backups include it (CMB-07).
- **Goal history is kept:** how each goal's day, week or month ended (reached, missed, kept under, over, no data,
  paused) is now stored once that period is over and its data is in, and never changes afterwards. After this update
  the app works out the history of every goal once, from the first day it has data, with a progress banner on Goals.
  Streaks, achievements and repeat counts will build on it. The database is upgraded once, history is kept
  (schema 11, GOAL-10, GOAL-18, GOAL-20).
- Settings › Data & backup › **Recalculate goal history** works the history out again with your goals as they are
  set now, after a confirmation, with progress and Cancel (GOAL-19).
- **Combined goals:** Goals has a new **Combined** tab. "Combine two goals" makes one goal that is met when either
  of two "at least" goals is, from any area: "5,000 steps or a ride today", "20m of Duolingo or a logged swim". It can
  be for today only, for a chosen day, or repeat. The tile shows both parts and which one made it; one reminder
  replaces the two goals' own reminders while it is on. Deleting one of its goals pauses it. Backups include it. The
  database is upgraded once, history is kept (schema 10, CMB-01 to CMB-06).
- Settings › Data & backup › **Export backup** saves your screen time, apps, categories, goals and goal log as a zip
  of CSV and JSON files where you choose, with progress and a summary when done. The format is open and documented
  (docs/EXPORT_FORMAT.md); fitness data is not included yet (DATA-01, DATA-04, DATA-05, DATA-14).
- **Import backup** reads such a file back. It shows what it would add and keep before changing anything, never
  overwrites what is on this phone, and adds nothing when imported twice. After a reinstall, say the file was made on
  this phone and the days before your current history come back; another phone's screen time is kept apart (stored
  and exported, not shown yet) (DATA-08, DATA-09a, DATA-16).
- The weekly automatic backup also saves an export next to the database copy, keeping the last 4 of each (DATA-15).
- Each session now records which phone it came from: the database is upgraded once, history is kept and stays this
  phone's (schema 9, DATA-06).
- Categories get a permanent id so exports and imports can match them: the database is upgraded once, history is
  kept (schema 8, DATA-06).
- The Fitness tab shows steps and rides only. Walks and hikes are still imported, and walking goals, their
  reminders and the goal editor work as before (FIT-20).

- Health Connect: the app can now store every kind of Health Connect data except medical records: hourly totals
  and averages, every exercise type with laps, segments and routes, sleep with stages, body measurements, vitals,
  nutrition and cycle tracking. Long series such as heart rate are kept as summaries only. These types are imported
  once their permissions are added in a later version (HCD-04..10).
- Cycle tracking and sexual activity are kept in a separate file that is never included in Android backup, a phone
  transfer or a saved backup file (HCD-09).
- Data deleted in Health Connect is hidden in Taskmonium too, and shown again if it comes back (HCD-13).
- The fitness sync and history import carry on with the other kinds of data when Health Connect rejects one, and
  mindfulness is stored per session only (Health Connect can't total it per hour on some phones).
- Settings › Fitness & Health Connect lists each kind of data by group (Activity, Body, Vitals, Sleep, Nutrition,
  Cycle, Mindfulness): allowed or not, whether its history is imported, and how much is stored; "Allow more" asks
  for the rest. Release builds still ask only for steps and exercise (HCD-12, HCD-14).
- Settings is now a short list with one row per area (Tracking, Notifications, Fitness & Health Connect,
  Appearance, Data & backup, Diagnostics, Privacy & about), each showing its state (UX-19).
- New Notifications page: whether Taskmonium may notify, and each kind (limits, goal reminders, personal reminders,
  fitness reminders) with a link to Android's switch for it (UX-19).
- Privacy & about: privacy statement, health note, version and the open-source licenses (PROD-10).
- Data & backup: "Back up every week" saves a copy to a folder you choose and keeps the last 4 (D-2).
- Charts show their scale (a line at the highest bar with its value); goal tiles keep names and numbers readable at
  large font sizes, in one column at 150 % and above (UX-05, UX-25).
- Screen time, fitness and personal goals are evaluated by one shared pipeline (ARCH-02; no visible change).
- Settings › Fitness: "Delete fitness data" removes every imported step count and activity, after a confirmation;
  connecting Health Connect again imports them again (PROD-12).
- Privacy policy link in Privacy & about, onboarding and Health Connect's permission screen; "Send feedback" opens
  your mail app (PROD-04, PROD-10, PROD-11).
- Year and month views count opens much faster on long histories; the database is upgraded once, history is kept
  (schema 6, ARCH-03).
- Categories screens no longer reload when you come back to them on the same day (ARCH-07).
- Room for more Health Connect data (sleep, body measurements, vitals, routes): the database is upgraded once,
  history is kept (schema 7, HCD-01). The fitness sync reads each data type on its own and picks up edits Health
  Connect reports (HCD-02, HCD-03; no visible change yet).

## 0.1.0 (2026-12-01, not published)

First version used on the owner's phone and shared with a tester as a debug build.

- Screen time per app and category for a day, week, month, year or custom dates, kept on the phone beyond Android's
  own few days of history; hidden apps; categories.
- Goals and limits per day, week, month or custom dates, with limit alerts and reminders; goal tiles and a hero
  ring; personal goals with a log and reminders.
- Fitness from Health Connect (read only): steps, walks, hikes and rides, history import, fitness goals and reminders.
- Data & backup: back up to a file and restore, copies kept before upgrades and restores, damaged-database
  recovery. Diagnostics: crashes and background jobs, shareable as text.
- No account, no server, no internet permission.
