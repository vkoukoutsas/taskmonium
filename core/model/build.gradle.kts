// Pure Kotlin data classes describing the domain (apps, usage sessions, daily usage, categories, goals & limits).
// No Android dependency -> every other module can depend on it, and it's trivially testable.
// Dates/times use java.time (fully available on every supported Android version, minSdk 31).
plugins {
    alias(libs.plugins.taskmonium.jvm.library)
    alias(libs.plugins.kover)
}

// INFRA-08: coverage gate at the measured baseline (docs/TESTING.md). Raise it as tests grow; never lower it.
kover {
    reports {
        filters {
            excludes {
                classes(
                    "*_Factory",
                    "*_Factory\$*",
                    "*_MembersInjector",
                    "*_Impl",
                    "*_Impl\$*",
                    "hilt_aggregated_deps.*",
                )
                annotatedBy("dagger.Module")
            }
        }
        verify {
            // lines; 52 % on 2026-12-07 (much of it is tested from core:domain)
            rule { minBound(50) }
        }
    }
}
