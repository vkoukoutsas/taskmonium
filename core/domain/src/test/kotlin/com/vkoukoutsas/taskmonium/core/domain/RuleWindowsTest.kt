package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.WeekFields

/** ARCH-02: the shared evaluation pipeline of all areas. */
class RuleWindowsTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val wednesday = LocalDate.of(2026, 12, 2)
    private val clock = ClockSnapshot(wednesday.atTime(15, 0).atZone(zone).toInstant().toEpochMilli(), zone)

    private fun rule(id: Long, period: RulePeriod, target: RuleTarget = RuleTarget.TotalScreenTime) =
        UsageRule(id, target, RuleType.LIMIT, 60, period = period, uid = "u$id")

    private fun progress(rules: List<UsageRule>, data: Map<DateWindow, Int>, today: LocalDate, weeks: WeekFields) =
        rules.map { rule ->
            val window = rule.period.windowFor(today, weeks)
            val used = (window?.let { data[it] } ?: 0).toLong()
            RuleProgress(rule, used = used, status = RuleStatus.ON_TRACK, window = window)
        }

    @Test
    fun `one data flow per distinct window, only for the selected rules`() = runTest {
        val opened = mutableListOf<DateWindow>()
        val set = RuleSet(
            listOf(
                rule(1, RulePeriod.Daily),
                rule(2, RulePeriod.Daily, RuleTarget.App("a")),
                rule(3, RulePeriod.Weekly),
                rule(4, RulePeriod.Monthly, RuleTarget.App("skip")),
            ),
            WeekFields.ISO,
        )

        val result = set.evaluateWindows(
            clock = clock,
            select = { (it.target as? RuleTarget.App)?.packageName != "skip" },
            observeWindow = { window ->
                opened += window
                flowOf(window.days)
            },
            evaluate = ::progress,
        ).first()

        assertThat(opened).containsExactly(
            DateWindow(wednesday, wednesday),
            DateWindow(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 6)),
        )
        assertThat(result.map { it.rule.id }).containsExactly(1L, 2L, 3L).inOrder()
        assertThat(result.map { it.used }).containsExactly(1L, 1L, 7L).inOrder()
    }

    @Test
    fun `no rules with a window opens nothing and still evaluates`() = runTest {
        val set = RuleSet(listOf(rule(1, RulePeriod.Daily)), WeekFields.ISO)

        val result = set.evaluateWindows(
            clock = clock,
            select = { false },
            observeWindow = { error("must not open a window") },
            evaluate = ::progress,
        ).first()

        assertThat(result).isEmpty()
    }

    @Test
    fun `the week setting decides the weekly window`() = runTest {
        val sundayStart = WeekFields.of(DayOfWeek.SUNDAY, 1)
        val opened = mutableListOf<DateWindow>()

        RuleSet(listOf(rule(1, RulePeriod.Weekly)), sundayStart).evaluateWindows(
            clock = clock,
            select = { true },
            observeWindow = { window ->
                opened += window
                flowOf(0)
            },
            evaluate = ::progress,
        ).first()

        assertThat(opened).containsExactly(DateWindow(LocalDate.of(2026, 11, 29), LocalDate.of(2026, 12, 5)))
    }
}
