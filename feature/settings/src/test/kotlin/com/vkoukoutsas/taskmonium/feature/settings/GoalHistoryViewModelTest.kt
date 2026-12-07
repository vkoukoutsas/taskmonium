package com.vkoukoutsas.taskmonium.feature.settings

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.domain.EvaluateCustomGoalsUseCase
import com.vkoukoutsas.taskmonium.core.domain.EvaluateFitnessRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.EvaluateUsageRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.FinalizeRuleResultsUseCase
import com.vkoukoutsas.taskmonium.core.model.ResultSource
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestRuleResultRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestTrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** GOAL-19: Settings › Data & backup › "Recalculate goal history". */
@OptIn(ExperimentalCoroutinesApi::class)
class GoalHistoryViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val today = LocalDate.of(2026, 12, 7)
    private val rules = TestUsageRuleRepository()
    private val usage = TestUsageRepository()
    private val fitness = TestFitnessRepository()
    private val userData = TestUserDataRepository()
    private val entries = TestGoalEntryRepository()
    private val results = TestRuleResultRepository()
    private val time = object : TimeSource {
        override fun nowMillis() = today.atTime(9, 0).atZone(zone()).toInstant().toEpochMilli()
        override fun zone(): ZoneId = ZoneId.of("Europe/Berlin")
    }
    private val finalize = FinalizeRuleResultsUseCase(
        EvaluateUsageRulesUseCase(usage, rules, userData, TestTrackingPolicyRepository()),
        EvaluateFitnessRulesUseCase(fitness, rules, userData),
        EvaluateCustomGoalsUseCase(entries, rules, userData),
        usage,
        fitness,
        results,
        time,
    )

    @Test
    fun `recalculating replaces every stored result with today's settings`() = runTest {
        val id = rules.saveRule(UsageRule(0, RuleTarget.Custom(), RuleType.MIN_GOAL, 1, targetLabel = "Walk"))
        usage.setFirstDay(today.minusDays(10))
        finalize()
        assertThat(results.all().map { it.source }.toSet()).containsExactly(ResultSource.BACKFILL)
        rules.saveRule(rules.current().single().copy(id = id, amount = 2))

        val viewModel = GoalHistoryViewModel(finalize)
        viewModel.recalculate()
        advanceUntilIdle()

        val all = results.all()
        assertThat(all).hasSize(9)
        assertThat(all.map { it.source }.toSet()).containsExactly(ResultSource.RECALC)
        assertThat(all.map { it.target }.toSet()).containsExactly(2L)
        assertThat(viewModel.progress.value).isNull()
    }
}
