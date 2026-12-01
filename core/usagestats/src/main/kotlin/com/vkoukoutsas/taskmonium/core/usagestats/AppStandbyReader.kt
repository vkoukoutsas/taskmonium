package com.vkoukoutsas.taskmonium.core.usagestats

import android.app.usage.UsageStatsManager
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/**
 * D-4 / RES-05 C: the standby bucket Android has put this app in. "Rare" and "Restricted" mean background work runs
 * about once a day or less, which can leave gaps in history. Shown in Diagnostics.
 */
fun interface AppStandbyReader {
    /** A readable bucket name ("Active", "Working set", "Frequent", "Rare", "Restricted"), or null if unknown. */
    fun standbyBucket(): String?
}

internal class SystemAppStandbyReader @Inject constructor(@ApplicationContext private val context: Context) :
    AppStandbyReader {

    override fun standbyBucket(): String? {
        val manager = context.getSystemService(UsageStatsManager::class.java) ?: return null
        return when (val bucket = manager.appStandbyBucket) {
            UsageStatsManager.STANDBY_BUCKET_ACTIVE -> "Active"
            UsageStatsManager.STANDBY_BUCKET_WORKING_SET -> "Working set"
            UsageStatsManager.STANDBY_BUCKET_FREQUENT -> "Frequent"
            UsageStatsManager.STANDBY_BUCKET_RARE -> "Rare"
            UsageStatsManager.STANDBY_BUCKET_RESTRICTED -> "Restricted"
            else -> "Other ($bucket)"
        }
    }
}
