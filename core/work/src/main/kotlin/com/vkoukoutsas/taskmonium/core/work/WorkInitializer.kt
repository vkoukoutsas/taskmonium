package com.vkoukoutsas.taskmonium.core.work

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.WorkManager
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.ApplicationScope
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.work.notifications.RuleNotifier
import com.vkoukoutsas.taskmonium.core.work.workers.AutoBackupWorker
import com.vkoukoutsas.taskmonium.core.work.workers.FitnessSyncWorker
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
    private val ruleCheck: dagger.Lazy<RuleCheckScheduler>,
    @ApplicationScope private val scope: CoroutineScope,
    @Dispatcher(AppDispatchers.IO) private val io: CoroutineDispatcher,
) {
    fun initialize() {
        scope.launch(io) {
            runCatching { scheduleIfChanged() }
            // D-6: the 15-minute rule check follows the rules (only while one can notify).
            runCatching { ruleCheck.get().follow() }
        }
    }

    /** Enqueues the periodic work unless this app version already did. Returns whether it enqueued. */
    internal fun scheduleIfChanged(): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stamp = "$SCHEDULE_VERSION:${appVersionCode()}"
        if (prefs.getString(KEY_STAMP, null) == stamp) return false
        schedule()
        prefs.edit()
            .putString(KEY_STAMP, stamp)
            .remove(RuleCheckScheduler.KEY_NEEDED)
            .apply()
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
        // GOAL-06: the rule check is scheduled by RuleCheckScheduler, only while a rule can notify (D-6).

        // FIT-07: hourly Health Connect catch-up. Does nothing until fitness is connected.
        workManager.enqueueUniquePeriodicWork(
            FitnessSyncWorker.UNIQUE_PERIODIC,
            ExistingPeriodicWorkPolicy.UPDATE,
            FitnessSyncWorker.periodicRequest(),
        )

        // D-2: daily check for the weekly backup to the user's folder. Returns at once while no folder is chosen.
        workManager.enqueueUniquePeriodicWork(
            AutoBackupWorker.UNIQUE_PERIODIC,
            ExistingPeriodicWorkPolicy.UPDATE,
            AutoBackupWorker.periodicRequest(),
        )
        notifier.ensureChannels() // RuleNotifier also ensures them before posting
    }

    private fun appVersionCode(): Long =
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))

    internal companion object {
        /** Bump when a request or channel changes without an app version change (rare: debug builds). */
        const val SCHEDULE_VERSION = 4 // 3: automatic backup check (D-2); 4: six-hourly syncs (SYNC-01)
        const val PREFS = "work_schedule"
        const val KEY_STAMP = "stamp"
    }
}
