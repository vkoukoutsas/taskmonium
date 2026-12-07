package com.vkoukoutsas.taskmonium.feature.fitness

import android.content.res.Resources
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.ActivityType
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

/** I18N-01: Fitness texts from string resources, in English and Greek. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FitnessTextsTest {
    private val res: Resources get() = RuntimeEnvironment.getApplication().resources
    private val today = LocalDate.of(2026, 12, 7)
    private val zone = ZoneOffset.UTC

    private fun at(day: LocalDate) = day.atTime(7, 10).toInstant(zone).toEpochMilli()

    @Test
    fun `hidden rides use plurals`() {
        assertThat(hiddenHeader(res, 1)).isEqualTo("1 hidden ride")
        assertThat(hiddenHeader(res, 3)).isEqualTo("3 hidden rides")
    }

    @Test
    fun `recent days are named, older ones dated`() {
        assertThat(dayAndTime(res, at(today), today, zone)).startsWith("Today ")
        assertThat(dayAndTime(res, at(today.minusDays(1)), today, zone)).startsWith("Yesterday ")
        assertThat(dayAndTime(res, at(today.minusDays(3)), today, zone)).startsWith("Fri ")
        assertThat(dayAndTime(res, at(LocalDate.of(2026, 11, 3)), today, zone)).startsWith("3 Nov ")
    }

    @Test
    fun `activity names`() {
        assertThat(res.getString(activityNameRes(ActivityType.BIKING))).isEqualTo("Ride")
        assertThat(res.getString(activityNameRes(ActivityType.BIKING_STATIONARY))).isEqualTo("Static bike")
    }

    @Test
    @Config(qualifiers = "el")
    fun `Greek texts`() {
        assertThat(hiddenHeader(res, 1)).isEqualTo("1 κρυφή διαδρομή")
        assertThat(hiddenHeader(res, 2)).isEqualTo("2 κρυφές διαδρομές")
        assertThat(dayAndTime(res, at(today), today, zone)).startsWith("Σήμερα ")
        assertThat(res.getString(activityNameRes(ActivityType.WALKING))).isEqualTo("Περπάτημα")
    }
}
