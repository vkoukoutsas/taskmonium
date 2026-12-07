package com.vkoukoutsas.taskmonium.feature.today

import android.content.res.Resources
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.DeviceInfo
import com.vkoukoutsas.taskmonium.core.model.OtherUsage
import com.vkoukoutsas.taskmonium.core.model.RetainedDailyTotal
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/** I18N-01: Screen time texts from string resources, in English and Greek, with plurals. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TodayTextsTest {
    private val res: Resources get() = RuntimeEnvironment.getApplication().resources
    private val day = LocalDate.of(2026, 12, 7)
    private val totals = listOf(RetainedDailyTotal("game", day, 80 * 60_000L), RetainedDailyTotal("chat", day, 60_000L))

    @Test
    fun `unlocks join the detail once any are recorded`() {
        assertThat(totalDetail(res, 1, 1, null)).isEqualTo("1 app · 1 open")
        assertThat(totalDetail(res, 4, 12, 0)).isEqualTo("4 apps · 12 opens")
        assertThat(totalDetail(res, 4, 12, 1)).isEqualTo("4 apps · 12 opens · 1 unlock")
        assertThat(totalDetail(res, 4, 12, 40)).isEqualTo("4 apps · 12 opens · 40 unlocks")
    }

    @Test
    fun `calendar periods show daily totals, rolling windows an approximate amount kept out of the total`() {
        val calendar = OtherUsage.of(totals)
        assertThat(otherAmountText(calendar)).doesNotContain("≈")
        assertThat(otherSupportingText(res, calendar)).isEqualTo("2 not-tracked apps · daily totals only")

        val rolling = OtherUsage.of(totals.take(1), isApproximate = true)
        assertThat(otherAmountText(rolling)).startsWith("≈ ")
        assertThat(otherSupportingText(res, rolling))
            .isEqualTo("1 not-tracked app · whole days, not in the total above")
    }

    @Test
    fun `the device chips put this phone and all devices first`() {
        val choice = DeviceChoice(others = listOf(DeviceInfo("tablet", "Tablet")))
        assertThat(deviceOptions(res, choice).map { it.second })
            .containsExactly("This phone", "All devices", "Tablet").inOrder()
    }

    @Test
    @Config(qualifiers = "en-rUS")
    fun `the fitness line names steps and active time`() {
        assertThat(fitnessTodayText(res, FitnessToday(4210, 42 * 60_000L))).isEqualTo("4,210 steps · 42m active")
        assertThat(fitnessTodayText(res, FitnessToday(null, 42 * 60_000L))).isEqualTo("42m active")
        assertThat(fitnessTodayText(res, FitnessToday(1, 0))).isEqualTo("1 step")
    }

    @Test
    @Config(qualifiers = "el")
    fun `Greek uses its own words and plurals`() {
        assertThat(totalDetail(res, 1, 3, 2)).isEqualTo("1 εφαρμογή · 3 ανοίγματα · 2 ξεκλειδώματα")
        assertThat(fitnessTodayText(res, FitnessToday(4210, 0))).isEqualTo("4.210 βήματα")
        assertThat(deviceOptions(res, DeviceChoice()).map { it.second })
            .containsExactly("Αυτό το τηλέφωνο", "Όλες οι συσκευές").inOrder()
    }
}
