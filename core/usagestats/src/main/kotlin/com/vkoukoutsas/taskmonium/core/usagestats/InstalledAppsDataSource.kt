package com.vkoukoutsas.taskmonium.core.usagestats

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.model.SystemAppCategory
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val systemCategory: SystemAppCategory,
    val isSystemApp: Boolean,
)

/** Labels/categories of installed apps, and which packages should be hidden from usage by default. */
interface InstalledAppsDataSource {
    /** Null if the package isn't installed or isn't visible to us (package visibility, see manifest). */
    suspend fun appInfo(packageName: String): InstalledAppInfo?

    /**
     * Packages whose foreground time is not "using an app": home-screen launchers, System UI, this app's
     * own process is kept (you can hide it yourself). Digital Wellbeing excludes launchers the same way.
     */
    suspend fun excludedByDefault(): Set<String>
}

internal class PackageManagerInstalledAppsDataSource @Inject constructor(
    @ApplicationContext private val context: Context,
    @Dispatcher(AppDispatchers.IO) private val ioDispatcher: CoroutineDispatcher,
) : InstalledAppsDataSource {

    private val pm: PackageManager = context.packageManager

    override suspend fun appInfo(packageName: String): InstalledAppInfo? = withContext(ioDispatcher) {
        try {
            val info = pm.applicationInfoCompat(packageName)
            InstalledAppInfo(
                packageName = packageName,
                label = pm.getApplicationLabel(info).toString(),
                systemCategory = info.category.toSystemCategory(),
                isSystemApp = info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
            )
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    override suspend fun excludedByDefault(): Set<String> = withContext(ioDispatcher) {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val launchers = pm.queryIntentActivitiesCompat(home).map { it.activityInfo.packageName }
        (launchers + SYSTEM_UI_PACKAGES).toSet()
    }

    private companion object {
        val SYSTEM_UI_PACKAGES = listOf("com.android.systemui", "android")
    }
}

// The *Flags overloads exist only on API 33+; the int-flag versions are deprecated there
// but are the only option on 31-32.
private fun PackageManager.applicationInfoCompat(packageName: String): ApplicationInfo =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        getApplicationInfo(packageName, 0)
    }

private fun PackageManager.queryIntentActivitiesCompat(intent: Intent): List<ResolveInfo> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        queryIntentActivities(intent, 0)
    }

private fun Int.toSystemCategory(): SystemAppCategory = when (this) {
    ApplicationInfo.CATEGORY_GAME -> SystemAppCategory.GAME
    ApplicationInfo.CATEGORY_AUDIO -> SystemAppCategory.AUDIO
    ApplicationInfo.CATEGORY_VIDEO -> SystemAppCategory.VIDEO
    ApplicationInfo.CATEGORY_IMAGE -> SystemAppCategory.IMAGE
    ApplicationInfo.CATEGORY_SOCIAL -> SystemAppCategory.SOCIAL
    ApplicationInfo.CATEGORY_NEWS -> SystemAppCategory.NEWS
    ApplicationInfo.CATEGORY_MAPS -> SystemAppCategory.MAPS
    ApplicationInfo.CATEGORY_PRODUCTIVITY -> SystemAppCategory.PRODUCTIVITY
    ApplicationInfo.CATEGORY_ACCESSIBILITY -> SystemAppCategory.ACCESSIBILITY
    else -> SystemAppCategory.UNDEFINED
}
