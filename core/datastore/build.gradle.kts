// Small key-value state via Jetpack DataStore:
//  - user preferences (theme, onboarding done)
//  - ingestion checkpoint (when we last copied OS usage events into Room)
// Not for collections of records - those go in Room.
plugins {
    alias(libs.plugins.taskmonium.android.library)
    alias(libs.plugins.taskmonium.hilt)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.core.datastore"
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.common)
    api(libs.androidx.datastore.preferences)
}
