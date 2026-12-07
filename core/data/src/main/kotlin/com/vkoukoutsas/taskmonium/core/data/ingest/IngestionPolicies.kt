package com.vkoukoutsas.taskmonium.core.data.ingest

import com.vkoukoutsas.taskmonium.core.database.dao.PrivacyDao
import com.vkoukoutsas.taskmonium.core.database.entity.RetainedDailyTotalEntity
import com.vkoukoutsas.taskmonium.core.database.entity.TrackingPolicyEntity
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import javax.inject.Inject

/** DNT-02: the tracking policies ingestion applies just before it writes; an interface for JVM tests. */
interface IngestionPolicies {
    suspend fun current(): List<TrackingPolicyEntity>

    suspend fun addCounted(totals: List<RetainedDailyTotalEntity>, countedUntil: Map<String, Long>)
}

internal class RoomIngestionPolicies @Inject constructor(private val dao: PrivacyDao) : IngestionPolicies {
    override suspend fun current() = dao.policies()

    override suspend fun addCounted(totals: List<RetainedDailyTotalEntity>, countedUntil: Map<String, Long>) =
        dao.addCounted(totals, countedUntil)
}

/** What one run stores once policies are applied. */
data class PolicyOutcome(
    val sessions: List<UsageSession>,
    val totals: List<RetainedDailyTotalEntity> = emptyList(),
    val countedUntil: Map<String, Long> = emptyMap(),
)

object TrackingPolicies {
    /**
     * DNT-02 / DNT-07, pure. Sessions of apps without a policy are kept as they are. DAILY_TOTALS: only time after the
     * app's `counted_until` becomes daily totals (so a recomputed window is never counted twice), and no session is
     * kept. EXCLUDE: nothing is kept. TRACKED: sessions are clipped to start at the cutoff of Track again.
     */
    fun apply(sessions: List<UsageSession>, policies: List<TrackingPolicyEntity>): PolicyOutcome {
        if (policies.isEmpty()) return PolicyOutcome(sessions)
        val byPackage = policies.associateBy { it.packageName }
        val kept = ArrayList<UsageSession>()
        val totals = HashMap<Pair<String, Long>, Long>()
        val counted = HashMap<String, Long>()
        sessions.forEach { session ->
            val policy = byPackage[session.packageName]
            when (policy?.mode) {
                null -> kept += session

                PrivacyDao.TRACKED -> clip(session, policy.effectiveMs)?.let { kept += it }

                PrivacyDao.DAILY_TOTALS -> {
                    val from = maxOf(session.startMillis, policy.countedUntilMs)
                    if (session.endMillis > from) {
                        val key = session.packageName to session.day.toEpochDay()
                        totals[key] = (totals[key] ?: 0) + (session.endMillis - from)
                        counted[session.packageName] = maxOf(counted[session.packageName] ?: 0, session.endMillis)
                    }
                }

                else -> Unit // EXCLUDE, or a mode this version does not know: store nothing
            }
        }
        return PolicyOutcome(
            sessions = kept,
            totals = totals.map { (key, ms) -> RetainedDailyTotalEntity(key.first, key.second, ms) },
            countedUntil = counted,
        )
    }

    private fun clip(session: UsageSession, cutoff: Long): UsageSession? = when {
        session.endMillis <= cutoff -> null
        session.startMillis < cutoff -> session.copy(startMillis = cutoff)
        else -> session
    }
}
