# ADR-0001: Record architecture decisions

- **Status:** accepted
- **Date:** 2026-11-30

## Context
Decisions about platform APIs (which usage source, how to enforce limits) have long-lived consequences and
non-obvious trade-offs (Play policy, OS retention). They must be findable later.

## Decision
Keep lightweight ADRs in `docs/adr/`, numbered, using `0000-template.md`. Supersede rather than edit accepted ones.

## Consequences
+ The "why" survives. − A few minutes per significant decision.
