// Repositories: the ONLY entry point the rest of the app uses to read/write data.
// Also home of INGESTION: raw OS usage events (core:usagestats) -> sessions -> Room (core:database).
// core:work only decides WHEN ingestion runs.
plugins {
    alias(libs.plugins.taskmonium.android.library)
    alias(libs.plugins.taskmonium.hilt)
    alias(libs.plugins.kover)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.core.data"
}

dependencies {
    api(projects.core.model)
    api(projects.core.common)
    implementation(projects.core.usagestats)
    implementation(projects.core.healthconnect)
    implementation(projects.core.database)
    implementation(projects.core.datastore)
    implementation(projects.core.portability) // DATA-05: the open export format
    implementation(libs.androidx.room.runtime) // REV-16: Delete all data clears and closes the Room databases
    implementation(libs.androidx.sqlite.framework) // REV-16: SupportSQLiteDatabase for the checkpoint

    testImplementation(projects.core.testing)
    testImplementation(libs.turbine)
    // INFRA-08: the Room-backed repositories run against a real in-memory database on Robolectric's SQLite.
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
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
            // lines; 81.5 % on 2026-12-08 (was 57.8 % on 2026-12-07)
            rule { minBound(80) }
        }
    }
}
