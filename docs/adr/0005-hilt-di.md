# ADR-0005: Hilt for dependency injection

- **Status:** accepted
- **Date:** 2026-11-30

## Context
ViewModels, a WorkManager worker and a singleton ingestor all need the same repositories. Tests need fakes.

## Decision
Hilt (KSP). `@HiltViewModel`, `@HiltWorker` with `HiltWorkerFactory` (default WorkManager initializer removed in the
manifest), `@Binds` modules per layer, `HiltTestRunner` for instrumented tests.

## Alternatives considered
- **Koin:** runtime resolution, errors at runtime. **Manual DI:** fine at this size, but no ViewModel/WorkManager integration.

## Consequences
+ Compile-time graph validation; same setup as tastymonium. − KSP build time.
