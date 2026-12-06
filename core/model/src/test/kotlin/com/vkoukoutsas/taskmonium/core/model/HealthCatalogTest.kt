package com.vkoukoutsas.taskmonium.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** HCD-04/06/07: hourly metrics and how they combine, nights, and the catalog's coverage. */
class HealthCatalogTest {
    private val hour = 3_600_000L
    private val berlin = ZoneId.of("Europe/Berlin")

    @Test
    fun `every hourly type has metrics with unique keys, and every metric belongs to a known type`() {
        HealthDataType.entries.filter { it.storage == HealthStorage.HOURLY }.forEach {
            assertTrue("$it has hourly metrics", HourlyMetrics.of(it).isNotEmpty())
        }
        val keys = HourlyMetrics.ALL.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        HourlyMetrics.ALL.filter { it.weightKey != null }.forEach {
            assertEquals(HourlyKind.COUNT, HourlyMetrics.byKey(it.weightKey!!)?.kind)
        }
        assertEquals(NutritionFields.ALL.size, HourlyMetrics.of(HealthDataType.NUTRITION).size)
        // Health Connect client 1.1.0 can't aggregate mindfulness on the platform (seen on a Pixel 8 Pro).
        assertTrue(HourlyMetrics.of(HealthDataType.MINDFULNESS).isEmpty())
        assertTrue(
            HealthDataType.SERIES.all {
                HourlyMetrics.of(it).isNotEmpty() || it.storage == HealthStorage.RECORD
            },
        )
    }

    @Test
    fun `exercise has one more item, so old installs read their exercise history again`() {
        assertTrue(HealthDataType.EXERCISE_ALL_ITEM in HealthDataType.EXERCISE.itemKeys)
        assertTrue("activity:walking" in HealthDataType.EXERCISE.itemKeys)
        assertEquals(HealthDataType.EXERCISE, HealthDataType.ofItem(HealthDataType.EXERCISE_ALL_ITEM))
    }

    @Test
    fun `session values are asked for only when their type is readable`() {
        val keys = SessionValueKeys.readableKeys(setOf(HealthDataType.STEPS, HealthDataType.HEART_RATE))
        assertEquals(setOf("steps", "heart_rate_bpm_avg", "heart_rate_bpm_max"), keys)
    }

    @Test
    fun `sums add up, extremes pick, and no hours is no data rather than zero`() {
        val steps = HourlyMetrics.byKey("steps")!!
        assertNull(HourlyMetrics.aggregate(steps, emptyList()))
        assertEquals(300.0, HourlyMetrics.aggregate(steps, listOf(HourSample(100.0), HourSample(200.0)))!!, 0.0)
        val min = HourlyMetrics.byKey("heart_rate_bpm_min")!!
        val max = HourlyMetrics.byKey("heart_rate_bpm_max")!!
        val hours = listOf(HourSample(52.0), HourSample(140.0))
        assertEquals(52.0, HourlyMetrics.aggregate(min, hours)!!, 0.0)
        assertEquals(140.0, HourlyMetrics.aggregate(max, hours)!!, 0.0)
    }

    @Test
    fun `an average is weighted by the measurements behind each hour`() {
        val avg = HourlyMetrics.byKey("heart_rate_bpm_avg")!!
        // One hour of 60 bpm from 3000 readings and one of 120 bpm from 1000 readings: 75, not 90.
        val weighted = listOf(HourSample(60.0, 3000.0), HourSample(120.0, 1000.0))
        assertEquals(75.0, HourlyMetrics.aggregate(avg, weighted)!!, 1e-9)
        // Without weights for every hour, the plain mean.
        assertEquals(90.0, HourlyMetrics.aggregate(avg, listOf(HourSample(60.0, 3000.0), HourSample(120.0)))!!, 1e-9)
    }

    @Test
    fun `asleep time leaves out awake stages, or is the whole night without stages`() {
        val night = SleepNight(
            "n",
            0,
            8 * hour,
            "ring",
            stages = listOf(
                SleepStage(0, hour, 4), // light
                SleepStage(hour, 2 * hour, 1), // awake
                SleepStage(2 * hour, 7 * hour, 5), // deep
                SleepStage(7 * hour, 8 * hour, 7), // awake in bed
            ),
        )
        assertEquals(6 * hour, night.asleepMillis)
        assertEquals(8 * hour, night.copy(stages = emptyList()).asleepMillis)
    }

    @Test
    fun `a night across the spring DST change is its real length and belongs to the day it ends`() {
        val start = ZonedDateTime.of(2026, 3, 28, 23, 0, 0, 0, berlin).toInstant().toEpochMilli()
        val end = ZonedDateTime.of(2026, 3, 29, 7, 0, 0, 0, berlin).toInstant().toEpochMilli()
        val night = SleepNight("n", start, end, "ring")
        assertEquals(7 * hour, night.asleepMillis) // the clock skipped an hour
        assertEquals(LocalDate.of(2026, 3, 29), night.day(berlin))
    }

    @Test
    fun `a night recorded in another zone belongs to the day it ended there`() {
        // Woke at 06:00 in Tokyo (+09:00); the phone is still on Berlin time, where it is 23:00 the day before.
        val end = Instant.parse("2026-04-30T21:00:00Z").toEpochMilli()
        val night = SleepNight("n", end - 8 * hour, end, "ring", endZoneOffsetSeconds = 9 * 3600)
        assertEquals(LocalDate.of(2026, 5, 1), night.day(berlin))
        assertEquals(LocalDate.of(2026, 4, 30), night.copy(endZoneOffsetSeconds = null).day(berlin))
    }

    @Test
    fun `stored counts use each type's own table and its fullest hourly metric`() {
        val counts = HealthStoredCounts.of(
            hourCounts = mapOf("heart_rate_bpm_avg" to 10, "heart_rate_count" to 12, "steps" to 5),
            sessions = 3,
            nights = 0,
            records = mapOf("weight" to 2),
            sensitive = mapOf("menstruation_flow" to 4),
        )
        assertEquals(
            mapOf(
                HealthDataType.HEART_RATE to 12,
                HealthDataType.STEPS to 5,
                HealthDataType.EXERCISE to 3,
                HealthDataType.WEIGHT to 2,
                HealthDataType.MENSTRUATION_FLOW to 4,
            ),
            counts,
        ) // no nights: sleep is left out, never 0
    }

    @Test
    fun `a type is imported when every item of it is, and not-allowed means offered but unreadable`() {
        val exerciseButOne = HealthDataType.EXERCISE.itemKeys - HealthDataType.EXERCISE_ALL_ITEM
        val imported = HealthDataType.importedTypes(setOf("metric:steps") + exerciseButOne)
        assertTrue(HealthDataType.STEPS in imported)
        assertTrue(HealthDataType.EXERCISE !in imported)

        val state = HealthPermissionState.NONE.copy(
            steps = true,
            offered = setOf(HealthDataType.STEPS, HealthDataType.WEIGHT),
        )
        assertEquals(setOf(HealthDataType.WEIGHT), state.notAllowed)
        assertEquals(setOf(HealthDataType.STEPS, HealthDataType.EXERCISE), HealthPermissionState.NONE.offered)
    }

    @Test
    fun `watch and phone recordings of one night count once, the one with stages first`() {
        val phone = SleepNight("phone", 0, 9 * hour, "phone")
        val watch = SleepNight("watch", hour, 8 * hour, "watch", stages = listOf(SleepStage(hour, 8 * hour, 4)))
        val nap = SleepNight("nap", 14 * hour, 15 * hour, "watch")
        val clusters = SleepCluster.of(listOf(nap, phone, watch))
        assertEquals(2, clusters.size)
        assertEquals("watch", clusters[0].primary.id)
        assertEquals(7 * hour, clusters[0].asleepMillis)
        assertEquals("nap", clusters[1].primary.id)
    }
}
