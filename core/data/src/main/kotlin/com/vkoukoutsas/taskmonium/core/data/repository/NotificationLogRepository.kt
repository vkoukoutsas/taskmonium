package com.vkoukoutsas.taskmonium.core.data.repository

import com.vkoukoutsas.taskmonium.core.datastore.NotificationLogDataSource
import java.time.LocalDate
import javax.inject.Inject

/** GOAL-06: notifications already posted, by key (see RuleNotification.key), so none is sent twice. */
interface NotificationLogRepository {
    suspend fun sentKeys(): Set<String>
    suspend fun markSent(keys: Collection<String>, today: LocalDate)
}

internal class DefaultNotificationLogRepository @Inject constructor(private val dataSource: NotificationLogDataSource) :
    NotificationLogRepository {
    override suspend fun sentKeys(): Set<String> = dataSource.sentKeys()
    override suspend fun markSent(keys: Collection<String>, today: LocalDate) = dataSource.markSent(keys, today)
}
