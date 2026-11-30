package com.vkoukoutsas.taskmonium.core.usagestats

import android.app.AppOpsManager
import android.content.Context
import android.os.Process
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Is the "Usage access" special permission granted to this app? */
interface UsageAccessChecker {
    fun hasUsageAccess(): Boolean
}

internal class AppOpsUsageAccessChecker @Inject constructor(
    @ApplicationContext private val context: Context,
) : UsageAccessChecker {

    override fun hasUsageAccess(): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java)
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        )
        return when (mode) {
            AppOpsManager.MODE_ALLOWED -> true
            // MODE_DEFAULT: fall back to the manifest permission check (some OEM/managed setups).
            AppOpsManager.MODE_DEFAULT ->
                context.checkCallingOrSelfPermission(android.Manifest.permission.PACKAGE_USAGE_STATS) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
            else -> false
        }
    }
}
