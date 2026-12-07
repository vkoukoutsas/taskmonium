package com.vkoukoutsas.taskmonium.buildlogic

import com.android.build.api.dsl.CommonExtension
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.jetbrains.kotlin.compose.compiler.gradle.ComposeCompilerGradlePluginExtension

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

    // INFRA-07: `-Ptaskmonium.composeReports=true` writes stability reports and metrics to build/compose-*/.
    if (providers.gradleProperty(COMPOSE_REPORTS).orNull == "true") {
        extensions.configure<ComposeCompilerGradlePluginExtension> {
            reportsDestination.set(layout.buildDirectory.dir("compose-reports"))
            metricsDestination.set(layout.buildDirectory.dir("compose-metrics"))
        }
    }
}

private const val COMPOSE_REPORTS = "taskmonium.composeReports"
