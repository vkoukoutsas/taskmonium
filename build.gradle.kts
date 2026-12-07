// Root build file. Plugins are declared here with `apply false` so that every module resolves the SAME plugin
// version (avoids classloader conflicts). Per-module configuration lives in build-logic/ convention plugins.
// Code-quality tooling (Spotless + detekt) is configured here because it spans the whole repository.

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    // No kotlin.android: AGP 9 compiles Kotlin itself ("built-in Kotlin"). kotlin.jvm stays (used by :core:model).
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.spotless)
    alias(libs.plugins.kover) apply false
    alias(libs.plugins.roborazzi) apply false
    alias(libs.plugins.aboutlibraries.android) apply false
}

// ---- Formatting: Spotless + ktlint (INFRA-03) ------------------------------------------------------------------
// `.\gradlew.bat spotlessApply` fixes formatting; `spotlessCheck` (CI) fails on unformatted files.
// ktlint reads its rules from .editorconfig (code style, Compose naming exception, max line length).
spotless {
    val ktlintVersion = libs.versions.ktlint.get()
    kotlin {
        target("**/src/**/*.kt")
        targetExclude("**/build/**")
        ktlint(ktlintVersion)
    }
    kotlinGradle {
        target("*.gradle.kts", "**/*.gradle.kts")
        targetExclude("**/build/**")
        ktlint(ktlintVersion)
    }
}

// ---- Static analysis: detekt (INFRA-03) ------------------------------------------------------------------------
// `.\gradlew.bat detekt` analyses every module with config/detekt/detekt.yml on top of the default rules.
subprojects {
    pluginManager.apply("dev.detekt")
    extensions.configure<dev.detekt.gradle.extensions.DetektExtension> {
        buildUponDefaultConfig.set(true)
        config.setFrom(rootProject.file("config/detekt/detekt.yml"))
        parallel.set(true)
    }
}
