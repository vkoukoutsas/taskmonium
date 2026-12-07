package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.FitnessHour
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncResult
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestCategoryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestNotificationLogRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestRuleResultRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestTrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** GOAL-06 / FIT-14 end to end without Android: rules + usage + fitness → due notifications → sent log. */
class CheckRuleNotificationsUseCaseTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 2)
    private val usage = TestUsageRepository()
    private val apps = TestAppRepository()
    private val categories = TestCategoryRepository()
    private val rules = TestUsageRuleRepository()
    private val log = TestNotificationLogRepository()
    private val fitness = TestFitnessRepository()
    private val userData = TestUserDataRepository()
    private val entries = TestGoalEntryRepository()
    private val time = object : TimeSource {
        var now = at(LocalTime.of(19, 0))
        override fun nowMillis() = now
        override fun zone(): ZoneId = this@CheckRuleNotificationsUseCaseTest.zone
    }

    private fun at(t: LocalTime) = today.atTime(t).atZone(zone).toInstant().toEpochMilli()

    private val useCase = CheckRuleNotificationsUseCase(
        usage,
        rules,
        ObserveRuleProgressUseCase(
            EvaluateUsageRulesUseCase(usage, rules, userData, TestTrackingPolicyRepository()),
            EvaluateFitnessRulesUseCase(fitness, rules, userData),
            EvaluateCustomGoalsUseCase(entries, rules, TestUserDataRepository()),
            apps,
            categories,
            TestRuleResultRepository(),
        ),
        log,
        time,
        fitness,
        userData,
    )

    @Before
    fun setUp() {
        val tracked = listOf(TrackedApp("duo", "Duolingo", categoryId = 2), TrackedApp("yt", "YouTube"))
        apps.setApps(tracked)
        usage.setApps(tracked)
        categories.setCategories(listOf(Category(2, "German learning", 0xFF43A047)))
        usage.setSessions(
            listOf(
                UsageSession("duo", at(LocalTime.of(8, 0)), at(LocalTime.of(8, 30)), today),
                UsageSession("yt", at(LocalTime.of(12, 0)), at(LocalTime.of(12, 50)), today),
            ),
        )
        fitness.setHours(listOf(FitnessHour(FitnessMetric.STEPS, at(LocalTime.of(9, 0)), 4210.0)))
    }

    @Test
    fun `without an enabled rule there is no refresh and nothing is due`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.App("yt"), RuleType.LIMIT, 60, enabled = false))
        assertThat(useCase.due()).isEmpty()
        assertThat(usage.refreshCount).isEqualTo(0)
        assertThat(fitness.syncCount).isEqualTo(0)
    }

    @Test
    fun `a goal reminder and a limit warning are due once, then recorded`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(2), RuleType.MIN_GOAL, 120))
        rules.saveRule(UsageRule(0, RuleTarget.App("yt"), RuleType.LIMIT, 60))
        val due = useCase.due() // 19:00: every reminder time of the day has passed
        assertThat(usage.refreshCount).isEqualTo(1) // fresh usage first
        assertThat(fitness.syncCount).isEqualTo(0) // no fitness rule: Health Connect isn't touched
        assertThat(due.map { it.title }).containsExactly(
            "German learning: 30m of 2h 00m",
            "YouTube: 50m of 1h 00m today",
        ).inOrder()

        useCase.markPosted(due)
        assertThat(useCase.due()).isEmpty()
    }

    @Test
    fun `a failed refresh or missing access sends nothing rather than stale numbers`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(2), RuleType.MIN_GOAL, 120))
        usage.refreshResult = IngestResult.Failed(IllegalStateException("boom"))
        assertThat(useCase.due()).isEmpty()
        usage.refreshResult = IngestResult.NoUsageAccess
        assertThat(useCase.due()).isEmpty()
    }

    @Test
    fun `a fitness reminder needs a successful Health Connect sync first`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 8000))
        val due = useCase.due().single()
        assertThat(fitness.syncCount).isEqualTo(1)
        assertThat(usage.refreshCount).isEqualTo(0)
        assertThat(due.domain).isEqualTo(TrackingDomain.FITNESS)
        assertThat(due.title).isEqualTo("Steps: 4,210 of 8,000")

        fitness.syncResult = FitnessSyncResult.NotConnected // e.g. no background permission
        assertThat(useCase.due()).isEmpty()
    }

    @Test
    fun `each area is gated on its own refresh`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(2), RuleType.MIN_GOAL, 120))
        rules.saveRule(UsageRule(0, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 8000))
        usage.refreshResult = IngestResult.NoUsageAccess
        assertThat(useCase.due().map { it.domain }).containsExactly(TrackingDomain.FITNESS)

        usage.refreshResult = IngestResult.NothingNew
        fitness.syncResult = FitnessSyncResult.Failed(IllegalStateException("hc"))
        assertThat(useCase.due().map { it.domain }).containsExactly(TrackingDomain.SCREEN_TIME)
    }

    @Test
    fun `fitness off sends no fitness notification and a reached goal is celebrated once`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 4000))
        val reached = useCase.due().single()
        assertThat(reached.kind).isEqualTo(RuleNotificationKind.GOAL_REACHED)
        assertThat(reached.title).isEqualTo("Goal reached: Steps")
        useCase.markPosted(listOf(reached))
        assertThat(useCase.due()).isEmpty()

        userData.setCelebrateFitnessGoals(false)
        rules.saveRule(UsageRule(0, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 3000, uid = "other"))
        assertThat(useCase.due()).isEmpty()

        userData.setFitnessEnabled(false)
        rules.saveRule(UsageRule(0, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 9000, uid = "third"))
        assertThat(useCase.due()).isEmpty()
    }
}
