package com.vkoukoutsas.taskmonium.core.testing.repository

import com.vkoukoutsas.taskmonium.core.data.diagnostics.DiagnosticsRepository
import com.vkoukoutsas.taskmonium.core.model.DiagnosticsReport
import com.vkoukoutsas.taskmonium.core.model.WorkOutcome

/** Keeps recorded job outcomes in memory, so worker tests can check what a run recorded. */
class TestDiagnosticsRepository : DiagnosticsRepository {
    /** (job name, outcome, error class) in recording order. */
    val recorded = mutableListOf<Triple<String, WorkOutcome, String?>>()

    override fun install() = Unit

    override suspend fun recordWork(name: String, outcome: WorkOutcome, error: Throwable?) {
        recorded += Triple(name, outcome, error?.let { it::class.java.simpleName })
    }

    override suspend fun report(): DiagnosticsReport = DiagnosticsReport(
        generatedAtMillis = 0,
        appVersion = "test",
        androidRelease = "test",
        sdkInt = 0,
        device = "test",
        databaseSizeBytes = 0,
        standbyBucket = null,
        lastIngestedAtMillis = null,
        workers = emptyList(),
        exits = emptyList(),
        crashes = emptyList(),
        copies = emptyList(),
    )

    override suspend fun clear() = recorded.clear()
}
