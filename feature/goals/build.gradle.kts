plugins {
    alias(libs.plugins.taskmonium.android.feature)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.feature.goals"
}

dependencies {
    implementation(libs.androidx.activity.compose) // notification permission request (GOAL-06)
}
