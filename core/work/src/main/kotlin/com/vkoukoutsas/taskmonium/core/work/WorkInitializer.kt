package com.vkoukoutsas.taskmonium.core.work

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.WorkManager
import com.vkoukoutsas.taskmonium.core.work.workers.UsageIngestionWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Called once from Application.onCreate(): makes sure the periodic ingestion job exists. */
class WorkInitializer @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun initialize() {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UsageIngestionWorker.UNIQUE_PERIODIC,
            // UPDATE keeps the schedule but applies changed constraints/period from a new app version.
            ExistingPeriodicWorkPolicy.UPDATE,
            UsageIngestionWorker.periodicRequest(),
        )
        // TODO(GOAL-06): schedule the limit monitor (only while at least one LIMIT rule is enabled).
    }
}
