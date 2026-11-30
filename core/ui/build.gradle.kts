// Domain-aware shared UI: composables that render core:model types (AppIcon, AppUsageRow, duration formatting)
// and are reused by more than one feature. Single-feature UI stays in that feature.
plugins {
    alias(libs.plugins.taskmonium.android.library)
    alias(libs.plugins.taskmonium.android.library.compose)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.core.ui"
}

dependencies {
    api(projects.core.designsystem)
    api(projects.core.model)
    implementation(libs.androidx.core.ktx) // Drawable.toBitmap() for app icons
}
