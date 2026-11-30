// Pure Kotlin data classes describing the domain (apps, usage sessions, daily usage, categories, goals & limits).
// No Android dependency -> every other module can depend on it, and it's trivially testable.
// Dates/times use java.time (fully available on every supported Android version, minSdk 31).
plugins {
    alias(libs.plugins.taskmonium.jvm.library)
}
