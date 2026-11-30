import com.android.build.api.dsl.ApplicationExtension
import com.vkoukoutsas.taskmonium.buildlogic.configureKotlinAndroid
import com.vkoukoutsas.taskmonium.buildlogic.libs
import com.vkoukoutsas.taskmonium.buildlogic.version
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/** Applied ONLY by :app, the module that produces the installable APK/AAB. */
class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.application") // AGP 9: Kotlin support is built in

        extensions.configure<ApplicationExtension> {
            configureKotlinAndroid(this)
            defaultConfig.targetSdk = libs.version("targetSdk").toInt()
        }
    }
}
