package com.vkoukoutsas.taskmonium.core.data.retention

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.ingest.UsageIngestor
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.database.dao.RetentionDao
import com.vkoukoutsas.taskmonium.core.model.UsageRetention
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** DATA-02: removes history outside the kept window; returns the number of rows removed. */
fun interface UsageHistoryCleanup {
    suspend operator fun invoke(): Int
}

/**
 * DATA-02: deletes screen-time history (sessions, kept "Other" totals, unlocks) older than the chosen
 * [UsageRetention], for every device. Runs under the ingestion lock, after goal history is finalized, so a goal
 * window is stored before its sessions go. "Forever" (the default) never deletes anything.
 */
class UsageRetentionCleaner @Inject constructor(
    private val userData: UserDataRepository,
    private val retentionDao: RetentionDao,
    private val ingestor: UsageIngestor,
    private val timeSource: TimeSource,
) : UsageHistoryCleanup {
    override suspend operator fun invoke(): Int {
        val retention = userData.userPreferences.first().usageRetention
        val firstKept = firstKeptDay(retention, timeSource.today()) ?: return 0
        val firstKeptMs = startOf(firstKept, timeSource.zone())
        return ingestor.exclusive { retentionDao.deleteBefore(firstKept.toEpochDay(), firstKeptMs) }
    }

    internal companion object {
        /** The oldest day kept: [UsageRetention.days] days counting [today], or null to keep everything. */
        fun firstKeptDay(retention: UsageRetention, today: LocalDate): LocalDate? =
            retention.days?.let { today.minusDays(it - 1L) }

        fun startOf(day: LocalDate, zone: ZoneId): Long = day.atStartOfDay(zone).toInstant().toEpochMilli()
    }
}
