import com.vkoukoutsas.taskmonium.buildlogic.libs
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

/** Dependency injection (Hilt = Dagger + Android integration), code generated at compile time via KSP. */
class HiltConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.google.devtools.ksp")
        pluginManager.apply("com.google.dagger.hilt.android")

        dependencies {
            add("implementation", libs.findLibrary("hilt-android").get())
            add("ksp", libs.findLibrary("hilt-compiler").get())
            add("androidTestImplementation", libs.findLibrary("hilt-android-testing").get())
            add("kspAndroidTest", libs.findLibrary("hilt-compiler").get())
        }
    }
}
