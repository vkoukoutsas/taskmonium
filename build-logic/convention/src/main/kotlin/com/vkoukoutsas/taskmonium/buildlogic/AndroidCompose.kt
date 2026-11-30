package com.vkoukoutsas.taskmonium.buildlogic

import com.android.build.api.dsl.CommonExtension
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

/** Enables Jetpack Compose and adds the Compose BOM + tooling to a module. */
internal fun Project.configureAndroidCompose(commonExtension: CommonExtension) {
    // Still a separate plugin under AGP 9 built-in Kotlin (it's a Kotlin compiler plugin, versioned with Kotlin).
    pluginManager.apply("org.jetbrains.kotlin.plugin.compose")

    commonExtension.buildFeatures.compose = true

    dependencies {
        // BOM = "bill of materials": one version that aligns all Compose artifacts.
        val bom = platform(libs.findLibrary("androidx-compose-bom").get())
        add("implementation", bom)
        add("androidTestImplementation", bom)
        add("implementation", libs.findLibrary("androidx-compose-ui-tooling-preview").get())
        add("debugImplementation", libs.findLibrary("androidx-compose-ui-tooling").get())
    }

    // TODO(INFRA-07): enable Compose compiler metrics/reports behind a -P flag for perf work.
}
