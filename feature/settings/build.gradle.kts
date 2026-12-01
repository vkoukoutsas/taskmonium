plugins {
    alias(libs.plugins.taskmonium.android.feature)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.feature.settings"
}

dependencies {
    implementation(libs.androidx.activity.compose) // D-2: system file picker for backup and restore
}
