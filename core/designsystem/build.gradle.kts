// Design system: theme (colors, typography) and BASIC components with no domain knowledge.
// If it knows what an app or usage session is, it belongs in :core:ui instead.
plugins {
    alias(libs.plugins.taskmonium.android.library)
    alias(libs.plugins.taskmonium.android.library.compose)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.core.designsystem"
}

dependencies {
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.material.icons.extended)
    api(libs.androidx.compose.ui)
}
