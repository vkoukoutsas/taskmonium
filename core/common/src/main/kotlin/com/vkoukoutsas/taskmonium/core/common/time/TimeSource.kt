package com.vkoukoutsas.taskmonium.core.common.time

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/**
 * "Now" and "which time zone", injectable so tests control them.
 *
 * Why not inject java.time.Clock? Clock.systemDefaultZone() captures the zone at creation; a singleton holding it
 * would keep the old zone after the user travels. Days ("Today", midnight splits) must follow the CURRENT zone.
 */
interface TimeSource {
    fun nowMillis(): Long
    fun zone(): ZoneId
    fun today(): LocalDate = Instant.ofEpochMilli(nowMillis()).atZone(zone()).toLocalDate()
}

internal class SystemTimeSource @Inject constructor() : TimeSource {
    override fun nowMillis(): Long = System.currentTimeMillis()
    override fun zone(): ZoneId = ZoneId.systemDefault()
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class TimeModule {
    @Binds abstract fun bindsTimeSource(impl: SystemTimeSource): TimeSource
}
