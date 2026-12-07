// Repositories: the ONLY entry point the rest of the app uses to read/write data.
// Also home of INGESTION: raw OS usage events (core:usagestats) -> sessions -> Room (core:database).
// core:work only decides WHEN ingestion runs.
plugins {
    alias(libs.plugins.taskmonium.android.library)
    alias(libs.plugins.taskmonium.hilt)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.core.data"
}

dependencies {
    api(projects.core.model)
    api(projects.core.common)
    implementation(projects.core.usagestats)
    implementation(projects.core.healthconnect)
    implementation(projects.core.database)
    implementation(projects.core.datastore)
    implementation(projects.core.portability) // DATA-05: the open export format

    testImplementation(projects.core.testing)
    testImplementation(libs.turbine)
}
