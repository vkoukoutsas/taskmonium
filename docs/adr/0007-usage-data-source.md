# ADR-0007: UsageStatsManager raw events as the usage data source

- **Status:** accepted
- **Date:** 2026-11-30

## Context
We need per-app foreground time per day, as accurate as Digital Wellbeing, from a Play-distributable app.
Full comparison of options: [USAGE_TRACKING.md §1](../USAGE_TRACKING.md#1-the-options-at-a-glance).

## Decision
Use **`UsageStatsManager.queryEvents()`** (ACTIVITY_RESUMED/PAUSED/STOPPED + SCREEN_*/KEYGUARD_*/DEVICE_*) behind
`UsageEventsDataSource`, gated by the **Usage access** special permission. Store derived sessions in Room.

## Alternatives considered
- **`queryUsageStats` aggregated buckets:** one call, longer retention, but imprecise at day boundaries and no
  sessions/opens. Kept as a future backfill (TRK-07).
- **AccessibilityService:** real-time and precise, but Play policy risk, heavy privacy footprint, "Restricted setting"
  friction on Android 13+. Not needed for tracking.
- **Foreground service polling:** battery, permanent notification; pointless for after-the-fact tracking.
- **System observers (`registerAppUsageObserver`):** system/privileged only.

## Consequences
+ Precise sessions, opens and times of day; policy-safe; no background service.
− We own the sessionization logic (ADR-0008). − Raw events are only retained a few days, so we must ingest regularly.
