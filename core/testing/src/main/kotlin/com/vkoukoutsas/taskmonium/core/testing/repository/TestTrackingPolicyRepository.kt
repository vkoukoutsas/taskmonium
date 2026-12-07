package com.vkoukoutsas.taskmonium.core.testing.repository

import com.vkoukoutsas.taskmonium.core.data.repository.TrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.model.RetainedDailyTotal
import com.vkoukoutsas.taskmonium.core.model.TrackingMode
import com.vkoukoutsas.taskmonium.core.model.TrackingPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** In-memory [TrackingPolicyRepository]; [now] stands for the confirmation time. */
class TestTrackingPolicyRepository(var now: Long = 0) : TrackingPolicyRepository {
    val policies = MutableStateFlow<List<TrackingPolicy>>(emptyList())

    /** Thrown by the next change instead of applying it (a rolled-back transaction). */
    var failure: Throwable? = null

    /** Kept daily totals (Other). */
    val retained = MutableStateFlow<List<RetainedDailyTotal>>(emptyList())

    override fun observePolicies(): Flow<List<TrackingPolicy>> = policies

    override fun observeRetainedTotals(firstDay: LocalDate, lastDay: LocalDate): Flow<List<RetainedDailyTotal>> =
        retained.map { rows -> rows.filter { it.day in firstDay..lastDay } }

    override suspend fun keepDailyTotals(packageName: String) = set(packageName, TrackingMode.DAILY_TOTALS)

    override suspend fun eraseAndExclude(packageName: String) = set(packageName, TrackingMode.EXCLUDE)

    override suspend fun trackAgain(packageName: String) {
        if (policies.value.any { it.packageName == packageName }) set(packageName, TrackingMode.TRACKED)
    }

    private fun set(packageName: String, mode: TrackingMode) {
        failure?.let { throw it }
        policies.value =
            (policies.value.filterNot { it.packageName == packageName } + TrackingPolicy(packageName, mode, now))
                .sortedBy { it.packageName }
    }
}
