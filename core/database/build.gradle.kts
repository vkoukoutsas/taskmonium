// Local persistence: Room (SQLite). The database is the app's long-term memory: the OS only keeps raw usage
// events for a few days, so everything we ever want to show (history, trends, streaks) must be copied here.
plugins {
    alias(libs.plugins.taskmonium.android.library)
    alias(libs.plugins.taskmonium.android.room)
    alias(libs.plugins.taskmonium.hilt)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.core.database"
}

dependencies {
    implementation(projects.core.model)
    // RES-01: the framework open helper is wrapped so a damaged file is renamed, not deleted.
    implementation(libs.androidx.sqlite.framework)

    // JVM migration tests (MigrationJvmTest) run Room on Robolectric's SQLite.
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.robolectric)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
