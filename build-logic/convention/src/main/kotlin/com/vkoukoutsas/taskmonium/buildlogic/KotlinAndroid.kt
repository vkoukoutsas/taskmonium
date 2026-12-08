package com.vkoukoutsas.taskmonium.buildlogic

import com.android.build.api.dsl.CommonExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

/** Access to gradle/libs.versions.toml from inside convention plugins. */
internal val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

internal fun VersionCatalog.version(alias: String): String = findVersion(alias).get().requiredVersion

/**
 * Settings shared by EVERY Android module (app and libraries):
 * SDK levels, Java/Kotlin bytecode target, compiler flags.
 */
internal fun Project.configureKotlinAndroid(commonExtension: CommonExtension) {
    // AGP 9 new DSL: CommonExtension is no longer generic; shared config uses property access.
    // Android 17 ships minor SDK releases (37.1, 37.2...). Compose 1.13+ requires compiling against >= 37.1,
    // so the compile SDK carries a minor level (SDK package `platforms;android-37.2`). targetSdk has no minor.
    commonExtension.compileSdk {
        version = release(libs.version("compileSdk").toInt()) {
            minorApiLevel = libs.version("compileSdkMinor").toInt()
        }
    }
    commonExtension.defaultConfig.minSdk = libs.version("minSdk").toInt()

    commonExtension.compileOptions.apply {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    commonExtension.lint.apply {
        abortOnError = true
        warningsAsErrors = false
        checkDependencies = true
        // I18N-01: every string needs its Greek translation (the JVM test AllModulesStringParityTest checks it too).
        error += "MissingTranslation"
    }

    // AGP 9 built-in Kotlin: configure the compile tasks directly.
    tasks.withType<KotlinJvmCompile>().configureEach {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            allWarningsAsErrors.set(true)
        }
    }

    configureTestTasks()
}

/**
 * Gradle 9 fails a Test task that finds no tests while "test sources" exist. Hilt/KSP generate test sources in
 * every Hilt module, so modules without tests yet (stubs, data sources) would fail `testDebugUnitTest`.
 */
internal fun Project.configureTestTasks() {
    tasks.withType<Test>().configureEach {
        failOnNoDiscoveredTests.set(false)
    }
}

/** Settings for pure-Kotlin (non-Android) modules such as :core:model. */
internal fun Project.configureKotlinJvm() {
    extensions.configure<org.gradle.api.plugins.JavaPluginExtension> {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    extensions.configure<KotlinJvmProjectExtension> {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            allWarningsAsErrors.set(true)
        }
    }
}
