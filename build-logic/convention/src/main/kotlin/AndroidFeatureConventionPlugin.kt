import com.vkoukoutsas.taskmonium.buildlogic.libs
import org.gradle.api.Plugin
import org.gradle.api.Project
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
            add("androidTestImplementation", project(":core:testing"))
            add("androidTestImplementation", libs.findLibrary("androidx-compose-ui-test-junit4").get())
            add("debugImplementation", libs.findLibrary("androidx-compose-ui-test-manifest").get())
        }
    }
}
