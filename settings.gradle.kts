// Root settings: declares where plugins/dependencies come from and which modules exist.

pluginManagement {
    // Our own Gradle convention plugins (shared build config) live in an included build.
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    // Forbid per-module repositories: one source of truth for where artifacts come from.
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Taskmonium"

// Allows `projects.core.model` style type-safe project accessors in build files.
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

// ---- Application shell ----
include(":app")

// ---- Core modules (shared, no UI flows of their own) ----
include(":core:common")
include(":core:model")
include(":core:portability") // DATA-05: open export format v1 (zip of JSON + monthly CSV), pure Kotlin
include(":core:usagestats") // the OS data source: UsageStatsManager events, usage-access check, installed apps
include(":core:healthconnect") // FIT: read-only Health Connect adapter (steps, walks, hikes, rides)
include(":core:database")
include(":core:datastore")
include(":core:data") // repositories + ingestion (raw OS events -> sessions -> Room)
include(":core:work") // WorkManager: periodic ingestion (later: limit monitoring)
include(":core:domain")
include(":core:designsystem")
include(":core:ui")
include(":core:testing")

// ---- Feature modules (one user-facing capability each; never depend on each other) ----
include(":feature:onboarding") // explain + grant "Usage access"
include(":feature:today") // daily dashboard: total screen time + per-app list, browse previous days
include(":feature:appdetail") // one app: last 7 days chart, sessions of the day
include(":feature:categories") // group apps into categories (M2)
include(":feature:goals") // goals & limits per app / category (M3)
include(":feature:fitness") // FIT: steps and activities from Health Connect
include(":feature:settings")
