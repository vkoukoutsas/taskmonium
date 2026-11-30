// Background SCHEDULING: WHEN ingestion runs.
//  - periodic work (hourly) so the OS log is copied into Room long before the OS purges it
//  - later (GOAL-06): limit monitoring + notifications
// The ingestion LOGIC lives in core:data (UsageIngestor); this module only schedules it.
plugins {
    alias(libs.plugins.taskmonium.android.library)
    alias(libs.plugins.taskmonium.hilt)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.core.work"
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.core.common)

    api(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.robolectric)
    testImplementation(projects.core.testing)
}
