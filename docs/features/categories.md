# Feature: Categories

- **Module:** `feature:categories`
- **Backlog epic:** CAT
- **Status:** first slice implemented (CAT-01/02/03/05/06, DET-03); device check, chart (CAT-04), suggestion
  chips and manual reorder open. Category rules wait for CAT-07/GOAL-11.

## Goal
Group apps ("Social", "Work", "Games", "Learning"...) and see time per group, because limits and goals often make
more sense per group than per app.

## User stories
CAT-01..08, TODAY-05, DET-03.

## Screens & states
| Screen | States | Notes |
|--------|--------|-------|
| Categories tab | Loading, Empty (seed offered), Success | List: color dot, name, today's time, % of total; donut chart (DES-05) |
| Category detail | Success | Apps in it with time; "Add apps" multi-select |
| Edit category sheet | — | Name, color, icon |
| Pick category (from app detail) | — | Bottom sheet list + "New category" |

## Data
- `categories(id, name, color_argb, icon_key, sort_order)`; `apps.category_id` FK **ON DELETE SET NULL** (already in schema v1).
- `CategoryRepository` (CRUD done, `seedDefaultsIfEmpty` = CAT-02), `AppRepository.setCategory`.
- `GetCategoryUsageUseCase` (done + tested): groups a `DailyUsage`; uncategorized last.
- Seeding (CAT-02) from `SystemAppCategory`: SOCIAL→Social, VIDEO+AUDIO→Entertainment, GAME→Games,
  PRODUCTIVITY→Productivity, NEWS→News, MAPS→Navigation, IMAGE→Photos; UNDEFINED stays uncategorized.
  Seed only once. Preserve assignments and intentionally cleared or deleted defaults after restart and retry.

## Navigation
Tab. Category detail → App detail (wired in `AppNavHost`).

## Scope for the first version (M2)
- **One category per app.** Group totals reconcile with tracked, non-hidden usage. Reduced daily totals appear separately as Other when DNT ships.
- Create, rename, recolor, reorder and delete categories (CAT-05).
- **Bulk assignment:** multi-select apps from a category's screen; single app from App detail (CAT-03, DET-03).
- **Uncategorized** is a real group: listed last, drillable like any category (CAT-01).
- Each category shows its usage total for the selected day; tap → its apps with their times (CAT-01).
- Default categories seeded once from the apps' declared category (CAT-02).

## History semantics (ADR-0013)
- **v1 is retroactive:** past days' category totals use each app's *current* category. Moving Instagram from Social
  to Entertainment changes Social's past totals too. The Categories screen states this ("Totals use current
  categories, also for past days") (CAT-06).
- Goal and limit history doesn't depend on this, because it reads daily snapshots that are never recomputed (GOAL-10).
- A full assignment history (CAT-08) only if snapshots turn out not to be enough.

## Edge cases & errors
- **Deleting a category that rules target (CAT-07):** the confirm dialog lists the affected rules and offers
  "Delete rules" or "Disable rules" (default: **Disable**); category delete + rule change happen in **one transaction**. Today rule targets
  store the category id as text (no FK), so this must be done explicitly until GOAL-11 adds a real FK.
- Apps installed after seeding: suggested category shown as a chip ("Suggested: Social") until assigned.
- Deleting a category → its apps become Uncategorized (FK `ON DELETE SET NULL`).
- An app marked **Do not track** disappears from its category (its `apps` row is erased); its time appears only
  in the usage screen's **Other** row, so category totals add up to the day total minus Other (see do-not-track.md).
- Category totals per week/month/year come with RANGE-10.

## Test plan
Seeding mapping test (runs once, never overwrites); ViewModel test with fakes (Uncategorized last and drillable,
bulk assignment); DAO test for SET NULL; transaction test for CAT-07 (category + rules deleted together, rollback on
failure).

## Open questions
- One category per app (current model) vs tags (many-to-many)? One keeps totals additive (no double counting). Keep.

## Implementation (2026-11-30)
| Piece | Where |
|-------|-------|
| Seeding (CAT-02) | `DefaultCategories` (core:model), `CategoryDao.seedIfEmpty` (one transaction: insert defaults, assign only uncategorized apps by system category), DataStore `categories_seeded`; triggered by `CategoriesViewModel` |
| Totals per period (CAT-01, RANGE-10) | `GetCategoryUsageUseCase(range)`: the usage screen's clipped, viewing-zone, non-hidden app totals grouped by current category, so groups add up to the usage total |
| Tab | `CategoriesScreen`: same selector, ◀ ▶, picker as Today; rows with color, time, share and app count; unused categories listed; Uncategorized last when used; "New category" |
| Detail | `CategoryDetailScreen` (`CategoryDetailRoute(categoryId, period)`, -1 = Uncategorized): members with time (unused members too), Add apps (search, multi-select), remove, Undo, edit, delete |
| App Detail (DET-03) | Category row → `CategoryPickerSheet` (core:ui) with "New category" |

Details decided while implementing:
- Unused categories stay in the list (0 min), so a goal category such as "German learning" is visible on days
  without use. Uncategorized is listed only when it has usage in the period.
- Uncategorized detail lists only apps used in the period; a real category lists all its non-hidden members.
- Hidden apps are neither counted nor offered in "Add apps".
- Apps seen after seeding stay uncategorized until assigned (suggestion chip still open).

## Delivery and acceptance dependencies

Deliver list, drill-down, single and bulk assignment, Uncategorized, basic CRUD and the history explanation together. The App Detail path depends on CAT-03. CAT-07 and GOAL-11 must be in place before category rules can be saved. Verify both deletion options and rollback. If disabled, the rule remains a retargetable draft with a null category FK and an optional display label.
