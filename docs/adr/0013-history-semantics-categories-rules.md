# ADR-0013: What past days show when categories or rules change

- **Status:** accepted (2026-11-30, as proposed)
- **Date:** 2026-11-30

## Context
Category totals are computed by joining sessions to the app's **current** `apps.category_id`
(`UsageSessionDao.observeAppUsageForDay`, `GetCategoryUsageUseCase`). Moving Instagram from Social to Entertainment
therefore changes Social's totals for **every past day**. The same is true for rules: evaluating a past day with
today's rule definition (e.g. a limit changed from 30 to 45 min) would silently turn a "missed" day into a
"respected" one, and break streaks.

Rules that target a category store the id as text (`usage_rules.target_value`), so the database can't clean them up
when a category is deleted.

## Decision
1. **Categories v1 (M2): retroactive by design.** Past category totals use current assignments. This is simple, and
   often what users expect ("show me my history the way I group apps now"). The UI says so explicitly (CAT-06).
2. **Rules: snapshot results, don't recompute (M3).** At the end of each day (or the first ingestion after it), store
   one row per active rule in `rule_day_results` (rule uid, day, used ms, limit minutes, type, status), with the
   category membership effective at that time (GOAL-10). History and streaks (GOAL-03) read only snapshots. Editing a
   rule or recategorizing an app affects today onward.
3. **Referential integrity:** typed rule target columns with an FK to `categories` (GOAL-11). Deleting a category
   shows the affected rules and deletes or disables them in the same transaction (CAT-07). The default button is
   **Disable**, which keeps the rule so it can be retargeted later.
4. **Only if needed later:** a full category assignment history (`app_category_history` with effective-from day,
   CAT-08) so past category totals keep their original grouping too.

## Alternatives considered
- **Full temporal model from the start** (assignment history + rule versions): exact, but costs every query a
  date-range join, with no clear benefit for one user in M2.
- **Recompute rule history on the fly:** no extra table, but results change when rules change, which makes streaks
  meaningless.
- **Cascade-delete rules with their category silently:** surprising data loss; the user should see and choose.

## Consequences
+ M2 stays simple; goal history and streaks are stable and honest.
+ Snapshots are tiny (rules × days) and portable: added to the export format as an additive file (`rule_results.csv`).
− Category totals for past days can change after recategorizing (documented in the UI).
− One extra table, a worker step and a migration in M3.

## Implementation note (2026-11-30)

Point 3 shipped in schema v2 (GOAL-11 / CAT-07): `usage_rules.target_package`, `target_category_id` (FK → categories,
ON DELETE SET NULL as a safety net), `uid`, `target_label`. `CategoryDao.deleteWithRules` disables (default) or deletes
the rules and deletes the category in one transaction; a disabled draft keeps the category's name as its label.
Snapshots (point 2, GOAL-10) are still open.

## Planning clarification

Keep the existing category history decision. Before enabling category rules, implement CAT-07 and GOAL-11 together: disabling a rule clears the deleted category's FK and keeps a retargetable draft. Enabled rules require a valid target. GOAL-10 preserves the rule definition and applicable membership before a later edit can change a closed day's result. Treat insufficiently covered days as unknown; test late evaluation, timezone changes and deletion before displaying streaks.
