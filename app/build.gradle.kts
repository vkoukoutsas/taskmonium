import com.android.build.api.dsl.ManagedVirtualDevice
import org.w3c.dom.Element
import java.util.Properties
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

// :app = the "composition root". It owns: the Application class, the single Activity,
// top-level navigation, WorkManager setup, signing & release config. It contains almost no business logic.

plugins {
    alias(libs.plugins.taskmonium.android.application)
    alias(libs.plugins.taskmonium.android.application.compose)
    alias(libs.plugins.taskmonium.hilt)
    alias(libs.plugins.kotlin.serialization)
    // PROD-10: collects the licenses of every dependency into res/raw/aboutlibraries.json at build time (offline).
    alias(libs.plugins.aboutlibraries.android)
}

// ---- Versioning -------------------------------------------------------------------------
// CI injects both (see .github/workflows/release.yml); local builds fall back to the current version
// (semantic versioning, versionCode = MAJOR*1_000_000 + MINOR*1_000 + PATCH).
val ciVersionCode = providers.environmentVariable("VERSION_CODE").orNull?.toInt() ?: 1_000
val ciVersionName = providers.environmentVariable("VERSION_NAME").orNull ?: "0.1.0-dev"

// ---- Signing ----------------------------------------------------------------------------
// Release signing material NEVER lives in git. Locally: keystore.properties (gitignored,
// see keystore.properties.example). In CI: env vars populated from GitHub secrets.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(key: String, env: String): String? =
    keystoreProps.getProperty(key) ?: providers.environmentVariable(env).orNull

android {
    // I18N-01: per-app language (Android 13+ Settings › Apps › Language) from the translated values-* folders.
    androidResources {
        generateLocaleConfig = true
    }

    // !! applicationId can NEVER change after the first Play upload (INFRA-01).
    namespace = "com.vkoukoutsas.taskmonium"

    defaultConfig {
        applicationId = "com.vkoukoutsas.taskmonium"
        versionCode = ciVersionCode
        versionName = ciVersionName
        testInstrumentationRunner = "com.vkoukoutsas.taskmonium.core.testing.HiltTestRunner"
        vectorDrawables.useSupportLibrary = true
    }

    signingConfigs {
        create("release") {
            val storePath = signingValue("storeFile", "SIGNING_STORE_FILE")
            if (storePath != null) {
                storeFile = file(storePath)
                storePassword = signingValue("storePassword", "SIGNING_STORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "SIGNING_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug" // debug & release side by side on the Pixel 9
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile != null }
        }
        // TODO(INFRA-09): add a `benchmark` build type for Macrobenchmark / Baseline Profiles.
    }

    // Reference test device: Pixel 8 Pro on Android 17 (API 37), as a Gradle Managed Device so the emulator definition
    // lives in the build, not on a developer's machine:  ./gradlew pixel8ProApi37DebugAndroidTest
    // (first run downloads the system image). See docs/TESTING.md#devices.
    testOptions {
        unitTests.isIncludeAndroidResources = true // I18N-01: Robolectric text tests read string resources
        managedDevices {
            allDevices {
                create<ManagedVirtualDevice>("pixel8ProApi37") {
                    device = "Pixel 8 Pro"
                    apiLevel = 37
                    systemImageSource = "aosp-atd" // Automated Test Device image: headless, fast
                    // A retail Pixel 8 Pro uses 4 KB memory pages (16 KB is a developer option). Match the real phone.
                    pageAlignment = ManagedVirtualDevice.PageAlignment.FORCE_4KB_PAGES
                }
            }
        }
    }

    buildFeatures {
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

// ---- SEC-09: permission guard -------------------------------------------------------------
// Fails when the merged release manifest asks for a permission that isn't in permissions-allowlist.txt, so no
// dependency can add INTERNET (or anything else) silently. Run by CI and the release workflow.
abstract class VerifyPermissionsTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val allowlist: RegularFileProperty

    @get:Input
    abstract val applicationId: Property<String>

    @TaskAction
    fun verify() {
        val allowed = allowlist.get().asFile.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { it.replace("\${applicationId}", applicationId.get()) }
            .toSet()
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isXIncludeAware = false
            isExpandEntityReferences = false
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        val manifestDoc = mergedManifest.get().asFile.inputStream().use { stream ->
            factory.newDocumentBuilder().parse(stream)
        }
        val androidNs = "http://schemas.android.com/apk/res/android"
        val requested = buildSet {
            for (tag in listOf("uses-permission", "uses-permission-sdk-23")) {
                val nodes = manifestDoc.getElementsByTagName(tag)
                for (i in 0 until nodes.length) {
                    val element = nodes.item(i) as? Element ?: continue
                    val permission = element.getAttributeNS(androidNs, "name")
                        .ifEmpty { element.getAttribute("android:name") }
                    if (permission.isNotEmpty()) {
                        add(permission)
                    }
                }
            }
        }
        val unexpected = requested - allowed
        if (unexpected.isNotEmpty()) {
            throw GradleException(
                "Permissions not in app/permissions-allowlist.txt: ${unexpected.sorted()}. " +
                    "Find the dependency that adds them, or add them to the allowlist after a product decision.",
            )
        }
        logger.lifecycle("Permissions OK: ${requested.size} requested, all allowed.")
    }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        tasks.register<VerifyPermissionsTask>("verify${variant.name.replaceFirstChar(Char::uppercase)}Permissions") {
            group = "verification"
            description = "Fails if the merged ${variant.name} manifest has a permission outside the allowlist."
            mergedManifest.set(variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.MERGED_MANIFEST))
            allowlist.set(layout.projectDirectory.file("permissions-allowlist.txt"))
            applicationId.set(variant.applicationId)
        }
    }
}

dependencies {
    // Features (app is the only module allowed to see all of them, to wire navigation)
    implementation(projects.feature.onboarding)
    implementation(projects.feature.today)
    implementation(projects.feature.appdetail)
    implementation(projects.feature.categories)
    implementation(projects.feature.goals)
    implementation(projects.feature.fitness)
    implementation(projects.feature.settings)

    // Core
    implementation(projects.core.designsystem)
    implementation(projects.core.ui)
    implementation(projects.core.common)
    implementation(projects.core.data)
    implementation(projects.core.model)
    implementation(projects.core.work)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.navigation.suite)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.hilt.work) // HiltWorkerFactory (Application provides WorkManager config)

    testImplementation(projects.core.testing)
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric) // I18N-01: text helpers read string resources in tests
    testImplementation(libs.androidx.compose.ui.test.junit4)

    androidTestImplementation(projects.core.testing)
    androidTestImplementation(projects.core.database)
    androidTestImplementation(projects.core.datastore)
    androidTestImplementation(libs.androidx.datastore.preferences)
    androidTestImplementation(libs.androidx.room.runtime)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
