package com.vkoukoutsas.taskmonium.core.work

import android.content.Context
import androidx.work.WorkManager
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.data.repository.WorkScheduleCanceller
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** SEC-03 / D-3: cancels every scheduled/running WorkManager job and clears persisted schedule state. */
internal class WorkManagerScheduleCanceller @Inject constructor(
    @ApplicationContext private val context: Context,
    @Dispatcher(AppDispatchers.IO) private val io: CoroutineDispatcher,
) : WorkScheduleCanceller {
    override suspend fun cancelAll() = withContext(io) {
        val workManager = WorkManager.getInstance(context)
        workManager.cancelAllWork().result.get()
        workManager.pruneWork().result.get()
        context.getSharedPreferences(WorkInitializer.PREFS, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        Unit
    }
}
