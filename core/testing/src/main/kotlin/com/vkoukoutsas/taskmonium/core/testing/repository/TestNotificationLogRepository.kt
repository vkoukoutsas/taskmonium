package com.vkoukoutsas.taskmonium.core.testing.repository

import com.vkoukoutsas.taskmonium.core.data.repository.NotificationLogRepository
import java.time.LocalDate

class TestNotificationLogRepository : NotificationLogRepository {
    val sent = linkedSetOf<String>()

    override suspend fun sentKeys(): Set<String> = sent.toSet()

    override suspend fun markSent(keys: Collection<String>, today: LocalDate) {
        sent += keys
    }
}
