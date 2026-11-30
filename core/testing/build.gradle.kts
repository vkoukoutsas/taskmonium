// Shared test infrastructure: fake repositories, test data, coroutine rules, Hilt test runner.
// Added as testImplementation/androidTestImplementation by other modules (never `implementation`).
plugins {
    alias(libs.plugins.taskmonium.android.library)
    alias(libs.plugins.taskmonium.hilt)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.core.testing"
}

dependencies {
    api(projects.core.data)
    api(projects.core.model)
    api(libs.junit4)
    api(libs.kotlinx.coroutines.test)
    api(libs.turbine)
    api(libs.truth)
    api(libs.androidx.test.runner)
    api(libs.hilt.android.testing)
}
