package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.GoalEntryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.RuleResultRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.ResultUnit
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TimeRange
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestNotificationLogRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestRuleResultRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestTrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** REV-18 / GOAL-06b: [PredictLimitHitUseCase] evaluates only matching screen-time LIMIT rules. */
class PredictLimitHitUseCaseTest {
    private val zone = ZoneId.of("UTC")
    private val today = LocalDate.of(2026, 12, 7) // Monday
    private val nowMillis = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private val min = 60_000L

    private val timeSource = object : TimeSource {
        override fun nowMillis() = this@PredictLimitHitUseCaseTest.nowMillis
        override fun zone(): ZoneId = this@PredictLimitHitUseCaseTest.zone
    }

    private val usage = TestUsageRepository()
    private val apps = TestAppRepository()
    private val rules = TestUsageRuleRepository()
    private val userData = TestUserDataRepository()
    private val fitness = TestFitnessRepository()
    private val entries = TestGoalEntryRepository()
    private val results = TestRuleResultRepository()
    private val notifications = TestNotificationLogRepository()

    private val usageRanges = mutableListOf<TimeRange>()
    private var fitnessCalls = 0
    private var entryCalls = 0
    private var resultCalls = 0

    private val countingUsage = object : UsageRepository by usage {
        override fun observeAppUsageInRange(range: TimeRange, includeExcluded: Boolean, devices: DeviceFilter) =
            usage.observeAppUsageInRange(range, includeExcluded, devices).also { usageRanges += range }
    }
    private val countingFitness = object : FitnessRepository by fitness {
        override fun observeHours(metric: FitnessMetric, range: TimeRange) =
            fitness.observeHours(metric, range).also { fitnessCalls++ }

        override fun observeSessions(range: TimeRange) = fitness.observeSessions(range).also { fitnessCalls++ }
    }
    private val countingEntries = object : GoalEntryRepository by entries {
        override fun observeTotals(window: DateWindow) = entries.observeTotals(window).also { entryCalls++ }
    }
    private val countingResults = object : RuleResultRepository by results {
        override fun observe(ruleUid: String, unit: ResultUnit, window: DateWindow) =
            results.observe(ruleUid, unit, window).also { resultCalls++ }
    }

    private val evaluateUsage = EvaluateUsageRulesUseCase(
        countingUsage,
        rules,
        userData,
        TestTrackingPolicyRepository(),
    )
    private val evaluateRepeat = EvaluateRepeatGoalsUseCase(
        evaluateUsage,
        EvaluateFitnessRulesUseCase(countingFitness, rules, userData),
        EvaluateCustomGoalsUseCase(countingEntries, rules, userData),
        countingResults,
    )
    private val useCase = PredictLimitHitUseCase(
        countingUsage,
        apps,
        evaluateUsage,
        evaluateRepeat,
        notifications,
        timeSource,
    )

    @Test
    fun `evaluates only matching screen-time limit rules and ignores other domains and rule types`() = runTest {
        apps.setApps(listOf(TrackedApp("yt", "YouTube", categoryId = 3L)))
        usage.setApps(listOf(TrackedApp("yt", "YouTube", categoryId = 3L)))
        usage.setSessions(listOf(UsageSession("yt", nowMillis - 40 * min, nowMillis - 5_000, today)))

        // Matching daily app limit (60m -> warn at 48m, 8m left).
        rules.saveRule(UsageRule(0, RuleTarget.App("yt"), RuleType.LIMIT, 60))
        // Non-matching or non-limit rules that must NOT trigger queries (e.g. Weekly window).
        rules.saveRule(UsageRule(0, RuleTarget.App("maps"), RuleType.LIMIT, 30, period = RulePeriod.Weekly))
        rules.saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.MAX_GOAL, 120, period = RulePeriod.Monthly))
        rules.saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.MIN_GOAL, 10, period = RulePeriod.Weekly))
        rules.saveRule(UsageRule(0, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 5000))
        rules.saveRule(UsageRule(0, RuleTarget.Custom(), RuleType.MIN_GOAL, 1, targetLabel = "Read"))

        val delay = useCase()

        // 40 min minus the 5 s the closed session ends before now: 8 min and 5 s to the 80 % warning.
        assertThat(delay).isEqualTo(8 * min + 5_000)
        assertThat(fitnessCalls).isEqualTo(0)
        assertThat(entryCalls).isEqualTo(0)
        assertThat(resultCalls).isEqualTo(0)
        // Only today's daily window was queried, never Weekly or Monthly windows.
        assertThat(usageRanges.map { it.firstDay to it.lastDay }).containsExactly(today to today)
    }

    @Test
    fun `excluded app returns null without evaluating any rules`() = runTest {
        apps.setApps(listOf(TrackedApp("launcher", "Launcher", isExcluded = true)))
        usage.setSessions(listOf(UsageSession("launcher", nowMillis - 10 * min, nowMillis - 1_000, today)))
        rules.saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60))

        assertThat(useCase()).isNull()
        assertThat(usageRanges).isEmpty()
        assertThat(fitnessCalls).isEqualTo(0)
        assertThat(entryCalls).isEqualTo(0)
    }

    @Test
    fun `repeat-count screen-time limit still predicts delay for today`() = runTest {
        apps.setApps(listOf(TrackedApp("yt", "YouTube")))
        usage.setApps(listOf(TrackedApp("yt", "YouTube")))
        usage.setSessions(listOf(UsageSession("yt", nowMillis - 40 * min, nowMillis - 5_000, today)))
        rules.saveRule(
            UsageRule(
                0,
                RuleTarget.App("yt"),
                RuleType.LIMIT,
                60,
                period = RulePeriod.Weekly,
                repeat = RuleRepeat(RepeatUnit.DAY, 3),
            ),
        )

        assertThat(useCase()).isEqualTo(8 * min + 5_000) // the stored session ends 5 s before now
        assertThat(fitnessCalls).isEqualTo(0)
        assertThat(entryCalls).isEqualTo(0)
    }
}
