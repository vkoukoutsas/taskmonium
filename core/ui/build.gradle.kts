// Domain-aware shared UI: composables that render core:model types (AppIcon, AppUsageRow, duration formatting)
// and are reused by more than one feature. Single-feature UI stays in that feature.
plugins {
    alias(libs.plugins.taskmonium.android.library)
    alias(libs.plugins.taskmonium.android.library.compose)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.core.ui"
}

dependencies {
    api(projects.core.designsystem)
    api(projects.core.model)
    implementation(libs.androidx.core.ktx) // Drawable.toBitmap() for app icons
    // FIT-02: the Health Connect permission dialog and settings intents (UI only; data goes through core:healthconnect)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.health.connect.client)
    // UX-31: the rule editor's closing message travels in the previous back stack entry's SavedStateHandle.
    implementation(libs.androidx.lifecycle.viewmodel.compose)
}

// INFRA-13: screenshot tests on the JVM (Robolectric native graphics). Goldens in src/test/screenshots;
// record with `recordRoborazziDebug`, compare with `verifyRoborazziDebug` (docs/TESTING.md).
dependencies {
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
