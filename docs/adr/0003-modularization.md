# ADR-0003: Multi-module architecture (app / core / feature)

- **Status:** accepted
- **Date:** 2026-11-30

## Context
MVP is daily tracking, but categories, goals, limits, enforcement and widgets are already planned. The OS usage APIs
are awkward and must not leak into ViewModels. The sibling project tastymonium uses the same layout.

## Decision
Modularize by **layer** in `core:*` and by **feature** in `feature:*` (Now in Android layout). All OS usage APIs are
isolated in `core:usagestats` (interfaces public, implementations internal); scheduling in `core:work`. Shared Gradle
config through convention plugins and a version catalog.

## Alternatives considered
- **Single module:** fastest start, no enforced boundaries.
- **api/impl split per feature:** too much ceremony for one developer.

## Consequences
+ Features can't see Room or UsageStatsManager; stub features (categories, goals) already have their place.
+ Pure-Kotlin `core:model`. − More build files (mitigated by convention plugins).
