package com.vkoukoutsas.taskmonium.core.data.repository

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.ingest.UsageIngestor
import com.vkoukoutsas.taskmonium.core.database.dao.PrivacyDao
import com.vkoukoutsas.taskmonium.core.model.TrackingMode
import com.vkoukoutsas.taskmonium.core.model.TrackingPolicy
import com.vkoukoutsas.taskmonium.core.usagestats.InstalledAppsDataSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * DNT-03 / DNT-04 / DNT-06 / DNT-07: stop or resume detailed tracking of an app. Each change first brings the data up
 * to date and then converts it in one transaction, while no ingestion or import runs (ADR-0014).
 */
interface TrackingPolicyRepository {
    fun observePolicies(): Flow<List<TrackingPolicy>>

    /** Detail goes; foreground time per day stays and later time is added per day. */
    suspend fun keepDailyTotals(packageName: String)

    /** Detail and daily totals go; nothing is stored until [trackAgain]. */
    suspend fun eraseAndExclude(packageName: String)

    /** Detail is stored again from now on; daily totals kept so far stay. */
    suspend fun trackAgain(packageName: String)
}

internal class DefaultTrackingPolicyRepository @Inject constructor(
    private val dao: PrivacyDao,
    private val ingestor: UsageIngestor,
    private val timeSource: TimeSource,
    private val installedApps: InstalledAppsDataSource,
) : TrackingPolicyRepository {
    override fun observePolicies(): Flow<List<TrackingPolicy>> = dao.observePolicies().map { rows ->
        rows.mapNotNull { row ->
            TrackingMode.entries.firstOrNull {
                it.name == row.mode
            }?.let { mode ->
                // DNT-06: no label is stored; read it live (null for an app that is not installed).
                TrackingPolicy(row.packageName, mode, row.effectiveMs, installedApps.appInfo(row.packageName)?.label)
            }
        }
    }

    override suspend fun keepDailyTotals(packageName: String) {
        ingestor.afterIngest { dao.keepDailyTotals(packageName, timeSource.nowMillis()) }
        dao.checkpointLog()
    }

    override suspend fun eraseAndExclude(packageName: String) {
        ingestor.afterIngest { dao.eraseAndExclude(packageName, timeSource.nowMillis()) }
        dao.checkpointLog()
    }

    override suspend fun trackAgain(packageName: String) {
        ingestor.afterIngest { dao.trackAgain(packageName, timeSource.nowMillis()) }
    }
}
