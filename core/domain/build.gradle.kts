// Use cases: reusable business operations that combine repositories
// (e.g. "today's usage grouped by category", "evaluate goals & limits against today's usage").
// Add a use case only when logic is shared or non-trivial; simple reads go straight to repositories.
plugins {
    alias(libs.plugins.taskmonium.android.library)
    alias(libs.plugins.taskmonium.hilt) // generates @Inject factories for the use cases
    alias(libs.plugins.kover)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.core.domain"
}

dependencies {
    api(projects.core.data)
    api(projects.core.model)
    implementation(libs.javax.inject)

    testImplementation(projects.core.testing)
    testImplementation(libs.turbine)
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
            // lines; 87.6 % on 2026-12-07
            rule { minBound(85) }
        }
    }
}
