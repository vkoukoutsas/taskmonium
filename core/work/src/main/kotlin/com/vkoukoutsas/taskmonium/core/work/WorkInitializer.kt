package com.vkoukoutsas.taskmonium.core.work

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.WorkManager
import com.vkoukoutsas.taskmonium.core.work.notifications.RuleNotifier
import com.vkoukoutsas.taskmonium.core.work.workers.FitnessSyncWorker
import com.vkoukoutsas.taskmonium.core.work.workers.RuleCheckWorker
import com.vkoukoutsas.taskmonium.core.work.workers.UsageIngestionWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Called once from Application.onCreate(): makes sure the periodic jobs and notification channels exist. */
class WorkInitializer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val notifier: RuleNotifier,
) {
    fun initialize() {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UsageIngestionWorker.UNIQUE_PERIODIC,
            // UPDATE keeps the schedule but applies changed constraints/period from a new app version.
            ExistingPeriodicWorkPolicy.UPDATE,
            UsageIngestionWorker.periodicRequest(),
        )
        // GOAL-06: limit warnings and goal reminders. Cheap when no rule is enabled (one table read).
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            RuleCheckWorker.UNIQUE_PERIODIC,
            ExistingPeriodicWorkPolicy.UPDATE,
            RuleCheckWorker.periodicRequest(),
        )
        // FIT-07: hourly Health Connect catch-up. Does nothing until fitness is connected.
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            FitnessSyncWorker.UNIQUE_PERIODIC,
            ExistingPeriodicWorkPolicy.UPDATE,
            FitnessSyncWorker.periodicRequest(),
        )
        notifier.ensureChannels()
    }
}
