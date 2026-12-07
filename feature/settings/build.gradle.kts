plugins {
    alias(libs.plugins.taskmonium.android.feature)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.feature.settings"
}

dependencies {
    implementation(libs.androidx.activity.compose) // D-2: system file picker for backup and restore
    implementation(libs.aboutlibraries.compose.m3) // PROD-10: licenses list (data generated on :app)
    testImplementation(libs.robolectric) // I18N-01: text helpers read string resources in tests
}
