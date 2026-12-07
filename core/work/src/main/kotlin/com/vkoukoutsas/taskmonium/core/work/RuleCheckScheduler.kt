package com.vkoukoutsas.taskmonium.core.work

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.WorkManager
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.work.workers.RuleCheckWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * D-6 / ARCH-05: the 15-minute rule check exists only while at least one rule can notify ([UsageRule.canNotify]).
 * Rules change only inside the app, so following the rules table while the process lives is enough: saving the first
 * limit or reminder schedules the job, pausing, archiving or deleting the last one cancels it. `UPDATE` keeps the
 * running schedule and applies a changed request after an app update.
 */
class RuleCheckScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val rules: UsageRuleRepository,
) {
    /** Emits whether the check is needed, once per change. */
    internal fun needed(): Flow<Boolean> =
        rules.observeRules().map { list -> list.any { it.canNotify } }.distinctUntilChanged()

    internal fun apply(needed: Boolean) {
        val prefs = context.getSharedPreferences(WorkInitializer.PREFS, Context.MODE_PRIVATE)
        if (prefs.contains(KEY_NEEDED) && prefs.getBoolean(KEY_NEEDED, !needed) == needed) return
        val workManager = WorkManager.getInstance(context)
        if (needed) {
            workManager.enqueueUniquePeriodicWork(
                RuleCheckWorker.UNIQUE_PERIODIC,
                ExistingPeriodicWorkPolicy.UPDATE,
                RuleCheckWorker.periodicRequest(),
            )
        } else {
            workManager.cancelUniqueWork(RuleCheckWorker.UNIQUE_PERIODIC)
            workManager.cancelUniqueWork(RuleCheckWorker.UNIQUE_PREDICTED) // GOAL-06b
        }
        prefs.edit().putBoolean(KEY_NEEDED, needed).apply()
    }

    /** Follows the rules for as long as the collecting scope lives. */
    internal suspend fun follow() {
        needed().collect { apply(it) }
    }

    internal companion object {
        const val KEY_NEEDED = "rule_check_needed"
    }
}
