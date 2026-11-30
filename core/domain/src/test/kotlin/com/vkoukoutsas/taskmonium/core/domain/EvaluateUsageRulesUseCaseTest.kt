package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.DailyUsage
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class EvaluateUsageRulesUseCaseTest {
    private val monday = LocalDate.of(2026, 11, 30)
    private val usage = DailyUsage(
        date = monday,
        apps = listOf(
            AppUsage(TrackedApp("insta", "Instagram", categoryId = 1), minutes(25), 10, 0),
            AppUsage(TrackedApp("tok", "TikTok", categoryId = 1), minutes(20), 5, 0),
            AppUsage(TrackedApp("duo", "Duolingo"), minutes(5), 1, 0),
        ),
    )

    @Test
    fun `limit statuses follow the warning threshold`() {
        val result = evaluate(
            rule(RuleTarget.App("insta"), RuleType.LIMIT, 60), // 25/60 -> on track
            rule(RuleTarget.App("insta"), RuleType.LIMIT, 30), // 25/30 = 83% -> warning
            rule(RuleTarget.App("insta"), RuleType.LIMIT, 25), // 100% -> exceeded
        )
        assertThat(result.map { it.status })
            .containsExactly(RuleStatus.ON_TRACK, RuleStatus.WARNING, RuleStatus.EXCEEDED).inOrder()
    }

    @Test
    fun `category and total targets sum the right apps`() {
        val result = evaluate(
            rule(RuleTarget.CategoryTarget(1), RuleType.MAX_GOAL, 60),
            rule(RuleTarget.TotalScreenTime, RuleType.LIMIT, 120),
        )
        assertThat(result.map { it.usedMillis }).containsExactly(minutes(45), minutes(50)).inOrder()
    }

    @Test
    fun `min goal is reached only at or above target`() {
        val result = evaluate(
            rule(RuleTarget.App("duo"), RuleType.MIN_GOAL, 15),
            rule(RuleTarget.App("duo"), RuleType.MIN_GOAL, 5),
        )
        assertThat(result.map { it.status }).containsExactly(RuleStatus.ON_TRACK, RuleStatus.REACHED).inOrder()
    }

    @Test
    fun `rules for other weekdays are not active and disabled rules are skipped`() {
        val result = evaluate(
            rule(RuleTarget.App("insta"), RuleType.LIMIT, 10, days = setOf(DayOfWeek.SATURDAY)),
            rule(RuleTarget.App("insta"), RuleType.LIMIT, 10).copy(enabled = false),
        )
        assertThat(result.map { it.status }).containsExactly(RuleStatus.NOT_ACTIVE_TODAY)
    }

    private fun evaluate(vararg rules: UsageRule) = EvaluateUsageRulesUseCase.evaluate(rules.toList(), usage)

    private fun rule(
        target: RuleTarget,
        type: RuleType,
        minutes: Int,
        days: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    ) = UsageRule(id = 0, target = target, type = type, minutesPerDay = minutes, activeDays = days)

    private fun minutes(m: Int) = m * 60_000L
}
