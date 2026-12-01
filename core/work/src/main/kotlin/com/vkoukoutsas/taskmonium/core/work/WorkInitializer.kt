package com.vkoukoutsas.taskmonium.core.work

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.WorkManager
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.ApplicationScope
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.work.notifications.RuleNotifier
import com.vkoukoutsas.taskmonium.core.work.workers.FitnessSyncWorker
import com.vkoukoutsas.taskmonium.core.work.workers.RuleCheckWorker
import com.vkoukoutsas.taskmonium.core.work.workers.UsageIngestionWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Called from Application.onCreate(): makes sure the periodic jobs and notification channels exist.
 *
 * ARCH-10: onCreate also runs for every worker run and notification tap, so the work is done off the main thread and
 * only when the schedule may have changed: on the first start, after an app update, or when [SCHEDULE_VERSION] is
 * bumped. WorkManager keeps enqueued periodic work across reboots and force-stops; clearing app data clears the
 * stamp too.
 */
class WorkInitializer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val notifier: RuleNotifier,
    @ApplicationScope private val scope: CoroutineScope,
    @Dispatcher(AppDispatchers.IO) private val io: CoroutineDispatcher,
) {
    fun initialize() {
        scope.launch(io) { scheduleIfChanged() }
    }

    /** Enqueues the periodic work unless this app version already did. Returns whether it enqueued. */
    internal fun scheduleIfChanged(): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stamp = "$SCHEDULE_VERSION:${appVersionCode()}"
        if (prefs.getString(KEY_STAMP, null) == stamp) return false
        schedule()
        prefs.edit().putString(KEY_STAMP, stamp).apply()
        return true
    }

    private fun schedule() {
        val workManager = WorkManager.getInstance(context)
        workManager.enqueueUniquePeriodicWork(
            UsageIngestionWorker.UNIQUE_PERIODIC,
            // UPDATE keeps the schedule but applies changed constraints/period from a new app version.
            ExistingPeriodicWorkPolicy.UPDATE,
            UsageIngestionWorker.periodicRequest(),
        )
        // GOAL-06: limit warnings and goal reminders. Cheap when no rule is enabled (one table read).
        workManager.enqueueUniquePeriodicWork(
            RuleCheckWorker.UNIQUE_PERIODIC,
            ExistingPeriodicWorkPolicy.UPDATE,
            RuleCheckWorker.periodicRequest(),
        )
        // FIT-07: hourly Health Connect catch-up. Does nothing until fitness is connected.
        workManager.enqueueUniquePeriodicWork(
            FitnessSyncWorker.UNIQUE_PERIODIC,
            ExistingPeriodicWorkPolicy.UPDATE,
            FitnessSyncWorker.periodicRequest(),
        )
        notifier.ensureChannels() // RuleNotifier also ensures them before posting
    }

    private fun appVersionCode(): Long =
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))

    private companion object {
        /** Bump when a request or channel changes without an app version change (rare: debug builds). */
        const val SCHEDULE_VERSION = 1
        const val PREFS = "work_schedule"
        const val KEY_STAMP = "stamp"
    }
}
