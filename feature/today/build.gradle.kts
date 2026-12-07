plugins {
    alias(libs.plugins.taskmonium.android.feature)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.feature.today"
}

dependencies {
    testImplementation(libs.robolectric) // I18N-01: text helpers read string resources in tests
}
