package com.vkoukoutsas.taskmonium.core.work.workers

import androidx.work.ListenableWorker
import com.vkoukoutsas.taskmonium.core.data.diagnostics.DiagnosticsRepository
import com.vkoukoutsas.taskmonium.core.model.WorkOutcome
import kotlinx.coroutines.CancellationException

/**
 * D-4 / RES-04: runs a worker's body and records how it ended for Settings → Diagnostics. An exception becomes a
 * retry (up to [maxAttempts]) or a failure instead of a crash; cancellation (WorkManager stopped the job) is passed on
 * and not recorded.
 */
@Suppress("TooGenericExceptionCaught") // any failure must be recorded and turned into a result
internal suspend fun DiagnosticsRepository.recordRun(
    name: String,
    runAttemptCount: Int,
    maxAttempts: Int,
    body: suspend () -> RunResult,
): ListenableWorker.Result {
    val outcome = try {
        body()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        RunResult.Failed(e)
    }
    val result = when (outcome) {
        RunResult.Done -> ListenableWorker.Result.success()

        RunResult.Retry -> ListenableWorker.Result.retry()

        is RunResult.Failed ->
            if (runAttemptCount < maxAttempts) ListenableWorker.Result.retry() else ListenableWorker.Result.failure()
    }
    val recorded = when (result) {
        is ListenableWorker.Result.Success -> WorkOutcome.SUCCESS
        is ListenableWorker.Result.Retry -> WorkOutcome.RETRY
        else -> WorkOutcome.FAILURE
    }
    runCatching { recordWork(name, recorded, (outcome as? RunResult.Failed)?.error) }
    return result
}

/** What a worker's body reports to [recordRun]. */
internal sealed interface RunResult {
    data object Done : RunResult

    /** Ask WorkManager to run again later (e.g. Health Connect rate limit); not a failure. */
    data object Retry : RunResult

    /** Retried until the attempts run out. [error] is recorded by class name. */
    data class Failed(val error: Throwable?) : RunResult
}
