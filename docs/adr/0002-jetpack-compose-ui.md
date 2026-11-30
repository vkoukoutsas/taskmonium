# ADR-0002: Jetpack Compose for all UI

- **Status:** accepted
- **Date:** 2026-11-30

## Context
New app, native Android, Kotlin. Needs lists, simple charts, adaptive layout.

## Decision
Jetpack Compose + Material 3 only (no XML layouts). Charts are drawn with Compose `Canvas` (no chart library).

## Alternatives considered
- **XML Views:** legacy, more code, harder previews/tests.
- **Charting library (Vico, MPAndroidChart):** richer, but a dependency for one 7-day bar chart. Reconsider for the period charts (RANGE-03: up to 48 hourly or 31 daily bars, which Canvas still handles well).

## Consequences
+ Previews, stateless `XxxContent` UI tests, dynamic color. − Compose performance needs care for long lists (INFRA-09).
