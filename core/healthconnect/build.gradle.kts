// FIT-01: the fitness data source. Everything that talks to Health Connect lives here, behind small interfaces
// (HealthDataSource, HealthConnectStatus), so the sync and everything above it run in plain JVM tests.
// Read only: the app never writes, edits or deletes Health Connect data (ADR-0015).
plugins {
    alias(libs.plugins.taskmonium.android.library)
    alias(libs.plugins.taskmonium.hilt)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.core.healthconnect"
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.common)
    implementation(libs.androidx.health.connect.client)
}
