// Root build file. Intentionally almost empty: plugins are declared here with `apply false`
// so that every module resolves the SAME plugin version (avoids classloader conflicts).
// Real per-module configuration lives in build-logic/ convention plugins.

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
    alias(libs.plugins.spotless) apply false
    alias(libs.plugins.kover) apply false
}

// TODO(INFRA-03): apply spotless + detekt to all subprojects here or via a convention plugin.
