package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.GoalEntryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.ResultSource
import com.vkoukoutsas.taskmonium.core.model.ResultStatus
import com.vkoukoutsas.taskmonium.core.model.ResultUnit
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleResult
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TimeRange
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestRuleResultRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestTrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** CMB-07: goals met on N days or weeks of their period, live and stored. */
class RepeatGoalsTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private var today = LocalDate.of(2026, 12, 10) // Thursday; ISO week Dec 7 – 13
    private val time = object : TimeSource {
        override fun nowMillis() = today.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        override fun zone(): ZoneId = this@RepeatGoalsTest.zone
    }
    private val rules = TestUsageRuleRepository()
    private val usage = TestUsageRepository()
    private val fitness = TestFitnessRepository()
    private val entries = TestGoalEntryRepository()
    private val userData = TestUserDataRepository()
    private val results = TestRuleResultRepository()
    private val evaluateRules = EvaluateUsageRulesUseCase(usage, rules, userData, TestTrackingPolicyRepository())
    private val evaluateFitness = EvaluateFitnessRulesUseCase(fitness, rules, userData)
    private val evaluateCustom = EvaluateCustomGoalsUseCase(entries, rules, userData)
    private val repeatGoals = EvaluateRepeatGoalsUseCase(evaluateRules, evaluateFitness, evaluateCustom, results)
    private val finalize = FinalizeRuleResultsUseCase(
        evaluateRules,
        evaluateFitness,
        evaluateCustom,
        usage,
        fitness,
        results,
        time,
    )

    /** "Walk on 3 days a week". */
    private val walk = UsageRule(
        0,
        RuleTarget.Custom(),
        RuleType.MIN_GOAL,
        1,
        period = RulePeriod.Weekly,
        targetLabel = "Walk",
        repeat = RuleRepeat(RepeatUnit.DAY, 3),
    )

    private fun day(dayOfMonth: Int) = LocalDate.of(2026, 12, dayOfMonth)

    private suspend fun progress(): List<RuleProgress> =
        repeatGoals.forRuleSet(evaluateRules.ruleSets().first(), ClockSnapshot(time.nowMillis(), zone)).first()

    @Test
    fun `days met so far count from stored results, the last days and today live`() = runTest {
        val id = rules.saveRule(walk)
        usage.setFirstDay(day(7))
        entries.log("uid-$id", day(7), 1, 0)
        entries.log("uid-$id", day(8), 1, 0)
        finalize() // Dec 7 and 8 are final on the 10th

        assertThat(results.all().map { it.unit }.toSet()).containsExactly(ResultUnit.DAY)
        val first = progress().single()
        assertThat(first.repeat!!.done).isEqualTo(2)
        assertThat(first.repeat!!.left).isEqualTo(4) // today and Dec 11 – 13; the 9th was missed
        assertThat(first.status).isEqualTo(RuleStatus.ON_TRACK)
        assertThat(first.repeat!!.current!!.rule.period).isEqualTo(RulePeriod.Daily)
        assertThat(first.repeat!!.current!!.rule.id).isEqualTo(id)

        entries.log("uid-$id", day(10), 1, 0)
        val done = progress().single()
        assertThat(done.repeat!!.done).isEqualTo(3)
        assertThat(done.status).isEqualTo(RuleStatus.REACHED)
        assertThat(done.fraction).isEqualTo(1f)
    }

    @Test
    fun `before the history is worked out, the last days are evaluated live`() = runTest {
        val id = rules.saveRule(walk)
        entries.log("uid-$id", day(8), 1, 0)
        entries.log("uid-$id", day(9), 1, 0)

        val progress = progress().single()

        assertThat(progress.repeat!!.done).isEqualTo(2)
        assertThat(results.all()).isEmpty()
    }

    @Test
    fun `a repeat goal is evaluated only by the repeat pipeline`() = runTest {
        rules.saveRule(walk)
        val set = evaluateRules.ruleSets().first()
        val clock = ClockSnapshot(time.nowMillis(), zone)
        assertThat(evaluateCustom.forRuleSet(set, clock).first()).isEmpty()
        assertThat(progress()).hasSize(1)
    }

    @Test
    fun `an at-most goal counts days kept under once they are over, and can become impossible`() = runTest {
        // "At most 2 coffees on 6 days a week".
        val coffee = walk.copy(
            target = RuleTarget.Custom(kind = CustomKind.AMOUNT, unit = "coffees"),
            type = RuleType.MAX_GOAL,
            amount = 2,
            targetLabel = "Coffee",
            repeat = RuleRepeat(RepeatUnit.DAY, 6),
        )
        val id = rules.saveRule(coffee)
        entries.log("uid-$id", day(7), 1, 0)
        entries.log("uid-$id", day(8), 4, 0) // over
        entries.log("uid-$id", day(9), 1, 0) // reaching the cap counts as over, as everywhere

        val progress = progress().single()

        assertThat(progress.repeat!!.done).isEqualTo(2) // the 7th and 9th; today isn't over yet
        assertThat(progress.repeat!!.left).isEqualTo(4) // today and Dec 11 – 13
        assertThat(progress.status).isEqualTo(RuleStatus.ON_TRACK)

        entries.log("uid-$id", day(10), 3, 0) // today over too: 2 + 3 days left < 6
        val impossible = progress().single()
        assertThat(impossible.repeat!!.isPossible).isFalse()
        assertThat(impossible.status).isEqualTo(RuleStatus.EXCEEDED)
    }

    @Test
    fun `the finalizer stores each day and then the week's count`() = runTest {
        val id = rules.saveRule(walk)
        usage.setFirstDay(day(7))
        listOf(7, 9, 11).forEach { entries.log("uid-$id", day(it), 1, 0) }
        today = day(16) // the week of the 7th is final

        finalize()

        val stored = results.all().filter { it.ruleUid == "uid-$id" }
        val days = stored.filter { it.unit == ResultUnit.DAY }
        assertThat(days.map { it.window.first }).containsExactlyElementsIn((7..14).map { day(it) })
        assertThat(days.count { it.status == ResultStatus.MET }).isEqualTo(3)
        val week = stored.single { it.unit == ResultUnit.PERIOD }
        assertThat(week.window).isEqualTo(DateWindow(day(7), day(13)))
        assertThat(week.status).isEqualTo(ResultStatus.MET)
        assertThat(week.amount).isEqualTo(3)
        assertThat(week.target).isEqualTo(3)
        assertThat(week.definition).contains(""""repeat":"DAY"""")
    }

    @Test
    fun `weeks count in the month they end in`() = runTest {
        // "Gym twice a week, in 2 weeks a month".
        val gym = walk.copy(
            amount = 2,
            period = RulePeriod.Monthly,
            targetLabel = "Gym",
            repeat = RuleRepeat(RepeatUnit.WEEK, 2),
        )
        val id = rules.saveRule(gym)
        usage.setFirstDay(LocalDate.of(2026, 11, 30))
        // Week Nov 30 – Dec 6 (ends in December) and week Dec 14 – 20.
        listOf(day(1), day(2), day(15), day(16)).forEach { entries.log("uid-$id", it, 1, 0) }
        today = LocalDate.of(2027, 1, 5)

        finalize()

        val stored = results.all().filter { it.ruleUid == "uid-$id" }
        assertThat(stored.filter { it.unit == ResultUnit.WEEK }.map { it.window.last })
            .containsAtLeast(day(6), day(13), day(20), day(27), LocalDate.of(2027, 1, 3))
        // November ends on the first day with data: its period is stored too, December is the one counted here.
        val december = stored.single { it.unit == ResultUnit.PERIOD && it.window == DateWindow(day(1), day(31)) }
        assertThat(december.status).isEqualTo(ResultStatus.MET)
        assertThat(december.amount).isEqualTo(2)
    }

    @Test
    fun `REV-18 skips live subscriptions for past units that already have stored results`() = runTest {
        today = day(15) // Dec 15; live window of 7 past units = Dec 8..14 + today Dec 15
        val id = rules.saveRule(walk.copy(period = RulePeriod.Monthly, repeat = RuleRepeat(RepeatUnit.DAY, 10)))
        val uid = "uid-$id"
        // Dec 8..13 already have stored results; only Dec 14 and Dec 15 need live evaluation.
        (8..13).forEach { d ->
            results.put(
                RuleResult(
                    ruleUid = uid,
                    unit = ResultUnit.DAY,
                    window = DateWindow(day(d), day(d)),
                    status = ResultStatus.MET,
                    amount = 1,
                    target = 1,
                    definition = "{}",
                    source = ResultSource.FINAL,
                    computedAtMs = 0,
                ),
            )
        }
        entries.log(uid, day(14), 1, 0) // live past day without stored result

        val observedWindows = mutableListOf<DateWindow>()
        val countingEntries = object : GoalEntryRepository by entries {
            override fun observeTotals(window: DateWindow) =
                entries.observeTotals(window).also { observedWindows += window }
        }
        val countedRepeat = EvaluateRepeatGoalsUseCase(
            evaluateRules,
            evaluateFitness,
            EvaluateCustomGoalsUseCase(countingEntries, rules, userData),
            results,
        )

        val item = countedRepeat.forRuleSet(
            evaluateRules.ruleSets().first(),
            ClockSnapshot(time.nowMillis(), zone),
        ).first().single()

        assertThat(item.repeat!!.done).isEqualTo(7) // 6 stored (Dec 8..13) + 1 live (Dec 14)
        assertThat(observedWindows).containsExactly(DateWindow(day(14), day(14)), DateWindow(day(15), day(15)))
    }

    @Test
    fun `REV-18 does not evaluate standalone combined parts at past unit clocks`() = runTest {
        today = day(10)
        // Weekly screen-time part (would query Dec 7..10 if evaluated standalone!) + Daily custom part.
        val screenPartId = rules.saveRule(
            UsageRule(0, RuleTarget.TotalScreenTime, RuleType.MIN_GOAL, 30, period = RulePeriod.Weekly),
        )
        val customPartId = rules.saveRule(walk.copy(period = RulePeriod.Daily, repeat = null))
        val comboRepeatId = rules.saveRule(
            UsageRule(
                0,
                RuleTarget.Combined(listOf("uid-$screenPartId", "uid-$customPartId")),
                RuleType.MIN_GOAL,
                UsageRule.COMBINED_AMOUNT,
                period = RulePeriod.Monthly,
                repeat = RuleRepeat(RepeatUnit.DAY, 5),
            ),
        )
        // Store Dec 1..8 for the combined repeat rule so only Dec 9 (past) and Dec 10 (today) are live.
        (1..8).forEach { d ->
            results.put(
                RuleResult(
                    ruleUid = "uid-$comboRepeatId",
                    unit = ResultUnit.DAY,
                    window = DateWindow(day(d), day(d)),
                    status = ResultStatus.NOT_MET,
                    amount = 0,
                    target = 100,
                    definition = "{}",
                    source = ResultSource.FINAL,
                    computedAtMs = 0,
                ),
            )
        }
        val dec9Start = day(9).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        usage.setSessions(listOf(UsageSession("app", dec9Start, dec9Start + 35 * 60_000L, day(9))))

        val usageRanges = mutableListOf<TimeRange>()
        val countingUsage = object : UsageRepository by usage {
            override fun observeAppUsageInRange(
                range: TimeRange,
                includeExcluded: Boolean,
                devices: DeviceFilter,
            ) = usage.observeAppUsageInRange(range, includeExcluded, devices).also { usageRanges += range }
        }
        val countedUsageEval = EvaluateUsageRulesUseCase(countingUsage, rules, userData, TestTrackingPolicyRepository())
        val countedRepeat = EvaluateRepeatGoalsUseCase(countedUsageEval, evaluateFitness, evaluateCustom, results)

        val progress = countedRepeat.forRuleSet(
            countedUsageEval.ruleSets().first(),
            ClockSnapshot(time.nowMillis(), zone),
        ).first().single()

        assertThat(progress.repeat!!.done).isEqualTo(1) // Dec 9 reached via the screen-time part
        // Only single-day windows Dec 9 and Dec 10 are queried (not weekly part Dec 7..10, nor Dec 1..8).
        assertThat(usageRanges.map { it.firstDay to it.lastDay }).containsExactly(day(9) to day(9), day(10) to day(10))
    }
}
