package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestCategoryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestNotificationLogRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** GOAL-06 end to end without Android: rules + usage → due notifications → sent log. */
class CheckRuleNotificationsUseCaseTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 2)
    private val usage = TestUsageRepository()
    private val apps = TestAppRepository()
    private val categories = TestCategoryRepository()
    private val rules = TestUsageRuleRepository()
    private val log = TestNotificationLogRepository()
    private val time = object : TimeSource {
        var now = at(LocalTime.of(19, 0))
        override fun nowMillis() = now
        override fun zone(): ZoneId = this@CheckRuleNotificationsUseCaseTest.zone
    }

    private fun at(t: LocalTime) = today.atTime(t).atZone(zone).toInstant().toEpochMilli()

    private val useCase = CheckRuleNotificationsUseCase(
        usage,
        rules,
        ObserveRuleProgressUseCase(EvaluateUsageRulesUseCase(usage, rules, TestUserDataRepository()), apps, categories),
        log,
        time,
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
    }

    @Test
    fun `without an enabled rule there is no refresh and nothing is due`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.App("yt"), RuleType.LIMIT, 60, enabled = false))
        assertThat(useCase.due()).isEmpty()
        assertThat(usage.refreshCount).isEqualTo(0)
    }

    @Test
    fun `a goal reminder and a limit warning are due once, then recorded`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.CategoryTarget(2), RuleType.MIN_GOAL, 120))
        rules.saveRule(UsageRule(0, RuleTarget.App("yt"), RuleType.LIMIT, 60))
        val due = useCase.due() // 19:00: every reminder time of the day has passed
        assertThat(usage.refreshCount).isEqualTo(1) // fresh usage first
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
}
