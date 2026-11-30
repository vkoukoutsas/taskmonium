import com.vkoukoutsas.taskmonium.buildlogic.configureKotlinJvm
import com.vkoukoutsas.taskmonium.buildlogic.libs
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

/**
 * Pure Kotlin/JVM module: no Android SDK on the classpath.
 * Faster to build/test and guarantees the code is platform-agnostic.
 */
class JvmLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.jvm")
        configureKotlinJvm()

        dependencies {
            add("testImplementation", libs.findLibrary("junit4").get())
            add("testImplementation", libs.findLibrary("truth").get())
        }
    }
}
