## What
<!-- Backlog item(s): e.g. TRK-04 -->

## Why

## How tested
- [ ] Unit tests added/updated
- [ ] Touches sessionization/ingestion? -> new `UsageSessionizerTest` case with the real event log that broke
- [ ] UI test or screenshot for visual changes (light + dark)
- [ ] Tried a **release** build if touching serialization/reflection/R8 rules
- [ ] Checked on the Pixel 9 (or the `pixel9Api37` managed device)

## Checklist
- [ ] No new dependency between two `feature:*` modules
- [ ] DB schema changed? -> version bumped, migration + exported schema JSON committed (history must survive)
- [ ] New permission? -> justified in description, Play policy / Data safety impact noted (docs/USAGE_TRACKING.md)
- [ ] Strings user-visible and consistent (I18N-01 moves them to strings.xml)
