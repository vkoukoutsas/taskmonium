import com.vkoukoutsas.taskmonium.buildlogic.libs
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.ProjectDependency
import org.gradle.kotlin.dsl.dependencies

/**
 * One plugin id that turns a module into a "feature module".
 * It encodes the architecture rules:
 *   - features may depend on core:ui / designsystem / domain / model, but NEVER on other features,
 *   - features never see core:database or core:usagestats (data SOURCES); only repositories/use cases.
 */
class AndroidFeatureConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("taskmonium.android.library")
        pluginManager.apply("taskmonium.android.library.compose")
        pluginManager.apply("taskmonium.hilt")
        pluginManager.apply("org.jetbrains.kotlin.plugin.serialization") // type-safe nav routes

        dependencies {
            add("implementation", project(":core:ui"))
            add("implementation", project(":core:designsystem"))
            add("implementation", project(":core:domain"))
            add("implementation", project(":core:model"))

            add("implementation", libs.findLibrary("androidx-core-ktx").get())
            add("implementation", libs.findLibrary("androidx-hilt-lifecycle-viewmodel-compose").get())
            add("implementation", libs.findLibrary("androidx-navigation-compose").get())
            add("implementation", libs.findLibrary("androidx-lifecycle-runtime-compose").get())
            add("implementation", libs.findLibrary("androidx-lifecycle-viewmodel-compose").get())
            add("implementation", libs.findLibrary("kotlinx-serialization-json").get())

            add("testImplementation", project(":core:testing"))
            add("testImplementation", libs.findLibrary("turbine").get())
            // REV-23: Robolectric Compose semantics tests (headings, toggles, touch targets) run on the JVM.
            add("testImplementation", libs.findLibrary("androidx-compose-ui-test-junit4").get())
            add("androidTestImplementation", project(":core:testing"))
            add("androidTestImplementation", libs.findLibrary("androidx-compose-ui-test-junit4").get())
            add("debugImplementation", libs.findLibrary("androidx-compose-ui-test-manifest").get())
        }
        enforceFeatureBoundaries()
    }

    /**
     * ARCH-16 (INFRA-05): the rules above fail the build instead of living only in docs. Production configurations
     * only; tests may use core:testing and whatever it brings.
     */
    private fun Project.enforceFeatureBoundaries() {
        val feature = path
        configurations.configureEach {
            if (name.contains("test", ignoreCase = true)) return@configureEach
            val configuration = name
            dependencies.withType(ProjectDependency::class.java).configureEach {
                val dependency = path
                check(dependency !in DATA_SOURCES && !dependency.startsWith(":feature:")) {
                    "$feature must not depend on $dependency ($configuration). Features use core:domain " +
                        "(repositories, use cases) and core:ui, never data sources or other features. " +
                        "See docs/ARCHITECTURE.md."
                }
            }
        }
    }

    private companion object {
        val DATA_SOURCES = setOf(
            ":core:database",
            ":core:datastore",
            ":core:usagestats",
            ":core:healthconnect",
            ":core:work",
        )
    }
}
