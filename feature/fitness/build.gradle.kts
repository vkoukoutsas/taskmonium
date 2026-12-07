// FIT-08 / FIT-09: the Fitness tab (steps, walks, hikes, rides from Health Connect) and activity detail.
plugins {
    alias(libs.plugins.taskmonium.android.feature)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.feature.fitness"
}

dependencies {
    implementation(libs.androidx.activity.compose) // Health Connect permission request (FIT-02)
    testImplementation(libs.robolectric) // I18N-01: text helpers read string resources in tests
}
