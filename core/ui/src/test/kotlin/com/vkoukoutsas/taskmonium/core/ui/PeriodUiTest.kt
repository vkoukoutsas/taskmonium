package com.vkoukoutsas.taskmonium.core.ui

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.BucketSize
import com.vkoukoutsas.taskmonium.core.model.TimeBucket
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

class PeriodUiTest {
    private val today = LocalDate.of(2026, 11, 30)

    @Test
    fun `picker lists weeks newest first back to the first recorded day`() {
        val weeks = pickerOptions(UsagePeriod.Week.containing(today), first = LocalDate.of(2026, 11, 10), today = today)
        assertThat(weeks.map { (it as UsagePeriod.Week).weekNumber }).containsExactly(49, 48, 47, 46).inOrder()
    }

    @Test
    fun `picker lists months and years with data`() {
        val first = LocalDate.of(2025, 11, 21)
        val months = pickerOptions(UsagePeriod.Month(YearMonth.of(2026, 11)), first, today)
        assertThat(months).hasSize(13)
        assertThat(months.first()).isEqualTo(UsagePeriod.Month(YearMonth.of(2026, 11)))
        assertThat(months.last()).isEqualTo(UsagePeriod.Month(YearMonth.of(2025, 11)))
        assertThat(pickerOptions(UsagePeriod.Year(2026), first, today))
            .containsExactly(UsagePeriod.Year(2026), UsagePeriod.Year(2025)).inOrder()
    }

    @Test
    fun `change is formatted with a real minus sign`() {
        assertThat(formatChange(-0.123)).isEqualTo("−12 %")
        assertThat(formatChange(0.08)).isEqualTo("+8 %")
        assertThat(formatChange(0.001)).isEqualTo("±0 %")
    }

    @Test
    fun `hourly and monthly-day labels are sparse`() {
        val noon = TimeBucket(0, 1, today.atTime(12, 0))
        val one = TimeBucket(0, 1, today.atTime(13, 0))
        assertThat(bucketLabel(noon, BucketSize.HOUR, 24, Locale.UK)).isEqualTo("12")
        assertThat(bucketLabel(one, BucketSize.HOUR, 24, Locale.UK)).isEmpty()
        val eighth = TimeBucket(0, 1, LocalDate.of(2026, 11, 8).atStartOfDay())
        val ninth = TimeBucket(0, 1, LocalDate.of(2026, 11, 9).atStartOfDay())
        assertThat(bucketLabel(eighth, BucketSize.DAY, 30, Locale.UK)).isEqualTo("8")
        assertThat(bucketLabel(ninth, BucketSize.DAY, 30, Locale.UK)).isEmpty()
        assertThat(bucketLabel(ninth, BucketSize.DAY, 7, Locale.UK)).isEqualTo("M")
    }
}
