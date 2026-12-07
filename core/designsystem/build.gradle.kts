// Design system: theme (colors, typography) and BASIC components with no domain knowledge.
// If it knows what an app or usage session is, it belongs in :core:ui instead.
plugins {
    alias(libs.plugins.taskmonium.android.library)
    alias(libs.plugins.taskmonium.android.library.compose)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.core.designsystem"
}

dependencies {
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.material.icons.extended)
    api(libs.androidx.compose.ui)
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
