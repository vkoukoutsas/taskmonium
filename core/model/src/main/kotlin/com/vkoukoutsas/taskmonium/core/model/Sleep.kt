package com.vkoukoutsas.taskmonium.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** A stage of a night as recorded; [stage] is Health Connect's STAGE_TYPE_* number. */
data class SleepStage(val startMillis: Long, val endMillis: Long, val stage: Int)

/** HCD-06: a night (or nap) as stored. A night belongs to the local day it ends ([day]). */
data class SleepNight(
    val id: String,
    val startMillis: Long,
    val endMillis: Long,
    val sourcePackage: String,
    val stages: List<SleepStage> = emptyList(),
    /** The recording's UTC offset at its end; preferred over the phone's zone for [day]. */
    val endZoneOffsetSeconds: Int? = null,
) {
    /** Stages except awake, awake in bed and out of bed; the whole session when there are no stages. */
    val asleepMillis: Long
        get() = if (stages.isEmpty()) {
            endMillis - startMillis
        } else {
            stages.filter { it.stage !in NOT_ASLEEP }.sumOf { (it.endMillis - it.startMillis).coerceAtLeast(0) }
        }

    /** The local day the night ends on, in the offset it was recorded in (else [zone]). */
    fun day(zone: ZoneId): LocalDate {
        val end = Instant.ofEpochMilli(endMillis)
        val offset = endZoneOffsetSeconds?.let { ZoneOffset.ofTotalSeconds(it) }
        return if (offset != null) end.atOffset(offset).toLocalDate() else end.atZone(zone).toLocalDate()
    }

    companion object {
        /** Health Connect STAGE_TYPE_AWAKE, STAGE_TYPE_OUT_OF_BED, STAGE_TYPE_AWAKE_IN_BED. */
        val NOT_ASLEEP: Set<Int> = setOf(1, 3, 7)
    }
}

/**
 * HCD-06: nights that overlap (the watch and the phone both recorded it) count once, like [ActivityCluster]. The
 * primary recording is the one with stages, then the longest.
 */
data class SleepCluster(val nights: List<SleepNight>) {
    init {
        require(nights.isNotEmpty())
    }

    val primary: SleepNight
        get() = nights.maxWith(
            compareBy<SleepNight> {
                it.stages.isNotEmpty()
            }.thenBy { it.endMillis - it.startMillis },
        )

    val asleepMillis: Long get() = primary.asleepMillis

    fun day(zone: ZoneId): LocalDate = primary.day(zone)

    companion object {
        fun of(nights: List<SleepNight>): List<SleepCluster> {
            val clusters = mutableListOf<MutableList<SleepNight>>()
            var clusterEnd = Long.MIN_VALUE
            nights.sortedBy { it.startMillis }.forEach { night ->
                if (clusters.isEmpty() || night.startMillis >= clusterEnd) {
                    clusters += mutableListOf(night)
                    clusterEnd = night.endMillis
                } else {
                    clusters.last() += night
                    clusterEnd = maxOf(clusterEnd, night.endMillis)
                }
            }
            return clusters.map { SleepCluster(it) }
        }
    }
}
