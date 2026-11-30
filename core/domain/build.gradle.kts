// Use cases: reusable business operations that combine repositories
// (e.g. "today's usage grouped by category", "evaluate goals & limits against today's usage").
// Add a use case only when logic is shared or non-trivial; simple reads go straight to repositories.
plugins {
    alias(libs.plugins.taskmonium.android.library)
    alias(libs.plugins.taskmonium.hilt) // generates @Inject factories for the use cases
}

android {
    namespace = "com.vkoukoutsas.taskmonium.core.domain"
}

dependencies {
    api(projects.core.data)
    api(projects.core.model)
    implementation(libs.javax.inject)

    testImplementation(projects.core.testing)
    testImplementation(libs.turbine)
}
