// The OS data source. Everything that talks to android.app.usage.UsageStatsManager, AppOpsManager
// (the "Usage access" special permission) and PackageManager (labels, icons, launchers) lives here,
// behind small interfaces, so the rest of the app is testable without a device.
// See docs/USAGE_TRACKING.md for why UsageStatsManager *events* (not aggregated buckets) are the primary source.
plugins {
    alias(libs.plugins.taskmonium.android.library)
    alias(libs.plugins.taskmonium.hilt)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.core.usagestats"
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.common)

    testImplementation(libs.robolectric)
}
