package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.model.AchievementKind
import com.vkoukoutsas.taskmonium.core.model.AchievementScope
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.GoalGroup
import com.vkoukoutsas.taskmonium.core.model.Milestones
import com.vkoukoutsas.taskmonium.core.model.ResultSource
import com.vkoukoutsas.taskmonium.core.model.ResultStatus
import com.vkoukoutsas.taskmonium.core.model.ResultUnit
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RuleResult
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAchievementRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestCategoryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalGroupRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestRuleResultRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestTrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** ACH-02 / ACH-03: achievements earned from stored results only. */
class EarnAchievementsTest {
    private val dec1 = LocalDate.of(2026, 12, 1)

    private fun result(
        uid: String,
        day: LocalDate,
        status: ResultStatus,
        type: String = "MIN_GOAL",
        metric: String = "CUSTOM_COUNT",
        target: String = "custom:CHECK:",
        period: String = "DAY",
        window: DateWindow = DateWindow(day, day),
        source: ResultSource = ResultSource.FINAL,
    ) = RuleResult(
        ruleUid = uid,
        unit = ResultUnit.PERIOD,
        window = window,
        status = status,
        amount = 1,
        target = 1,
        definition = """{"type":"$type","metric":"$metric","amount":1,"period":"$period","target":"$target"}""",
        source = source,
        computedAtMs = 0,
    )

    private val names = mapOf("walk" to "Walk", "read" to "Read", "limit" to "Screen time")
    private val context = EarnAchievementsUseCase.Context(names)

    @Test
    fun `milestones are 1, 5, 10 … 100, then every 50`() {
        assertThat(Milestones.reached(0)).isEmpty()
        assertThat(Milestones.reached(12)).containsExactly(1, 5, 10).inOrder()
        assertThat(Milestones.reached(160).takeLast(2)).containsExactly(100, 150).inOrder()
        assertThat(Milestones.reached(200).takeLast(2)).containsExactly(150, 200).inOrder()
        assertThat(Milestones.next(0)).isEqualTo(1)
        assertThat(Milestones.next(10)).isEqualTo(15)
        assertThat(Milestones.next(100)).isEqualTo(150)
        assertThat(Milestones.next(170)).isEqualTo(200)
    }

    @Test
    fun `the n-th completion earns milestone n on its day, limits kept count, deleted goals earn nothing`() {
        val walks = (0 until 12).map { result("walk", dec1.plusDays(it.toLong()), ResultStatus.MET) } +
            result("walk", dec1.plusDays(12), ResultStatus.NOT_MET)
        val limits = (0 until 5).map {
            result("limit", dec1.plusDays(it.toLong()), ResultStatus.RESPECTED, type = "LIMIT", metric = "SCREEN_TIME")
        }
        val gone = listOf(result("deleted", dec1, ResultStatus.MET))

        val earned = EarnAchievementsUseCase.completions(walks + limits + gone, names)

        val walk = earned.filter { it.ruleUid == "walk" }
        assertThat(walk.map { it.threshold }).containsExactly(1, 5, 10)
        assertThat(walk.single { it.threshold == 10 }.earnedDay).isEqualTo(dec1.plusDays(9))
        assertThat(walk.first().ruleName).isEqualTo("Walk")
        assertThat(earned.filter { it.ruleUid == "limit" }.map { it.threshold }).containsExactly(1, 5)
        assertThat(earned.none { it.ruleUid == "deleted" }).isTrue()
    }

    @Test
    fun `a perfect day needs every applicable goal met, limits and paused goals don't count`() {
        val results = listOf(
            // Day 1: both met, a limit over doesn't spoil it.
            result("walk", dec1, ResultStatus.MET),
            result("read", dec1, ResultStatus.MET),
            result("limit", dec1, ResultStatus.OVER, type = "LIMIT", metric = "SCREEN_TIME"),
            // Day 2: one missed.
            result("walk", dec1.plusDays(1), ResultStatus.MET),
            result("read", dec1.plusDays(1), ResultStatus.NOT_MET),
            // Day 3: one paused, one not running, one met.
            result("walk", dec1.plusDays(2), ResultStatus.MET),
            result("read", dec1.plusDays(2), ResultStatus.PAUSED),
            // Day 4: only a limit kept: no applicable goal, no perfect day.
            result("limit", dec1.plusDays(3), ResultStatus.RESPECTED, type = "LIMIT", metric = "SCREEN_TIME"),
        )

        val earned = EarnAchievementsUseCase.perfectPeriods(results, context)

        val total = earned.filter { it.scope == AchievementScope.TOTAL && it.kind == AchievementKind.PERFECT_DAYS }
        assertThat(total.map { it.threshold }).containsExactly(1)
        assertThat(total.single().earnedDay).isEqualTo(dec1)
        // Personal goals had perfect days; screen time had only a limit, so it earns nothing.
        assertThat(earned.map { it.scope }.toSet()).containsExactly(AchievementScope.TOTAL, AchievementScope.PERSONAL)
    }

    @Test
    fun `perfect weeks and months come from weekly and monthly goals, runs from days in a row`() {
        val weeks = (0 until 5).map { i ->
            val start = LocalDate.of(2026, 11, 2).plusWeeks(i.toLong()) // Mondays
            result("walk", start, ResultStatus.MET, period = "WEEK", window = DateWindow(start, start.plusDays(6)))
        }
        val month = result(
            "read",
            dec1,
            ResultStatus.MET,
            period = "MONTH",
            window = DateWindow(dec1, LocalDate.of(2026, 12, 31)),
        )
        val days = (0 until 8).map { result("walk", dec1.plusDays(it.toLong()), ResultStatus.MET) }

        val earned = EarnAchievementsUseCase.perfectPeriods(weeks + month + days, context)
            .filter { it.scope == AchievementScope.TOTAL }

        val weekly = earned.filter { it.kind == AchievementKind.PERFECT_WEEKS }
        assertThat(weekly.map { it.threshold }).containsExactly(1, 5)
        assertThat(earned.filter { it.kind == AchievementKind.PERFECT_MONTHS }.map { it.threshold }).containsExactly(1)
        val runs = earned.filter { it.kind == AchievementKind.PERFECT_RUN }
        assertThat(runs.map { it.threshold }).containsExactly(3, 7)
        assertThat(runs.single { it.threshold == 7 }.earnedDay).isEqualTo(dec1.plusDays(6))
    }

    @Test
    fun `categories cover goals on them and on their apps, groups cover their goals`() {
        val results = listOf(
            result("duo", dec1, ResultStatus.MET, metric = "SCREEN_TIME", target = "app:com.duolingo"),
            result("learn", dec1, ResultStatus.MET, metric = "SCREEN_TIME", target = "category:7"),
            result("walk", dec1, ResultStatus.NOT_MET),
        )
        val withGroups = context.copy(
            appCategories = mapOf("com.duolingo" to 7L),
            categoryNames = mapOf(7L to "Learning"),
            groups = listOf(GoalGroup("g", "Morning", ruleUids = setOf("duo", "learn"))),
        )

        val earned = EarnAchievementsUseCase.perfectPeriods(results, withGroups)

        val category = earned.single {
            it.scope == AchievementScope.CATEGORY && it.kind == AchievementKind.PERFECT_DAYS
        }
        assertThat(category.scopeRef).isEqualTo("7")
        assertThat(category.scopeName).isEqualTo("Learning")
        assertThat(earned.single { it.scope == AchievementScope.GROUP }.scopeName).isEqualTo("Morning")
        assertThat(earned.none { it.scope == AchievementScope.TOTAL }).isTrue() // the walk was missed
        assertThat(earned.single { it.scope == AchievementScope.SCREEN_TIME }.threshold).isEqualTo(1)
    }

    @Test
    fun `the history earns achievements once, with their real days, and a later run adds only new ones`() = runTest {
        val zone = ZoneId.of("Europe/Berlin")
        var today = LocalDate.of(2026, 12, 9)
        val time = object : TimeSource {
            override fun nowMillis() = today.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
            override fun zone(): ZoneId = zone
        }
        val rules = TestUsageRuleRepository()
        val usage = TestUsageRepository()
        val fitness = TestFitnessRepository()
        val entries = TestGoalEntryRepository()
        val userData = TestUserDataRepository()
        val results = TestRuleResultRepository()
        val achievements = TestAchievementRepository()
        val earn = EarnAchievementsUseCase(
            results,
            rules,
            TestAppRepository(),
            TestCategoryRepository(),
            TestGoalGroupRepository(),
            achievements,
            time,
        )
        val finalize = FinalizeRuleResultsUseCase(
            EvaluateUsageRulesUseCase(usage, rules, userData, TestTrackingPolicyRepository()),
            EvaluateFitnessRulesUseCase(fitness, rules, userData),
            EvaluateCustomGoalsUseCase(entries, rules, userData),
            usage,
            fitness,
            results,
            time,
            earn,
        )
        val id = rules.saveRule(UsageRule(0, RuleTarget.Custom(), RuleType.MIN_GOAL, 1, targetLabel = "Walk"))
        usage.setFirstDay(dec1)
        (1..7).forEach { entries.log("uid-$id", LocalDate.of(2026, 12, it), 1, 0) }

        finalize() // Dec 1 – 7 are final on the 9th

        val first = achievements.all()
        assertThat(first.filter { it.kind == AchievementKind.COMPLETIONS }.map { it.threshold }).containsExactly(1, 5)
        assertThat(first.single { it.kind == AchievementKind.COMPLETIONS && it.threshold == 5 }.earnedDay)
            .isEqualTo(LocalDate.of(2026, 12, 5))
        assertThat(first.map { it.source }.toSet()).containsExactly(ResultSource.BACKFILL)
        val runs = first.filter { it.kind == AchievementKind.PERFECT_RUN && it.scope == AchievementScope.TOTAL }
        assertThat(runs.map { it.threshold }).containsExactly(3, 7)

        entries.log("uid-$id", LocalDate.of(2026, 12, 8), 1, 0)
        today = today.plusDays(1)
        finalize()
        assertThat(achievements.all().size).isEqualTo(first.size) // 8 completions reach no new milestone
        assertThat(achievements.uncelebrated()).hasSize(first.size)
    }

    @Test
    fun `names resolve app labels and exclude archived goals from progress`() = runTest {
        val rules = TestUsageRuleRepository()
        val apps = TestAppRepository()
        apps.setApps(listOf(TrackedApp("com.duolingo", "Duolingo")))
        rules.saveRule(UsageRule(0, RuleTarget.App("com.duolingo"), RuleType.MIN_GOAL, 15, uid = "duo"))
        rules.saveRule(
            UsageRule(
                0,
                RuleTarget.Custom(),
                RuleType.MIN_GOAL,
                1,
                uid = "archived",
                targetLabel = "Old",
                archivedAt = 10L,
            ),
        )
        rules.saveRule(
            UsageRule(
                0,
                RuleTarget.Combined(listOf("duo", "steps")),
                RuleType.MIN_GOAL,
                UsageRule.COMBINED_AMOUNT,
                uid = "combo",
            ),
        )
        rules.saveRule(
            UsageRule(
                0,
                RuleTarget.Fitness(RuleMetric.STEPS),
                RuleType.MIN_GOAL,
                5000,
                uid = "steps",
                partOnly = true,
            ),
        )

        val earn = EarnAchievementsUseCase(
            TestRuleResultRepository(),
            rules,
            apps,
            TestCategoryRepository(),
            TestGoalGroupRepository(),
            TestAchievementRepository(),
            object : TimeSource {
                override fun nowMillis() = 0L
                override fun zone() = ZoneId.of("UTC")
            },
        )
        val milestones = earn.progress()
        assertThat(milestones.map { it.ruleUid to it.name }).containsExactly(
            "combo" to "Duolingo or Steps",
            "duo" to "Duolingo",
        )
    }

    @Test
    fun `1-day and 7-day custom or once goals are not misclassified as perfect days or weeks`() {
        val custom1d = result("c1", dec1, ResultStatus.MET, period = "CUSTOM", window = DateWindow(dec1, dec1))
        val once1d = result("o1", dec1, ResultStatus.MET, period = "ONCE", window = DateWindow(dec1, dec1))
        val custom7d = result(
            "c7",
            dec1,
            ResultStatus.MET,
            period = "CUSTOM",
            window = DateWindow(dec1, dec1.plusDays(6)),
        )
        val missedCustom1d = result(
            "c2",
            dec1.plusDays(1),
            ResultStatus.NOT_MET,
            period = "CUSTOM",
            window = DateWindow(dec1.plusDays(1), dec1.plusDays(1)),
        )
        val daily = result("walk", dec1.plusDays(1), ResultStatus.MET, period = "DAY")

        val earned = EarnAchievementsUseCase.perfectPeriods(
            listOf(custom1d, once1d, custom7d, missedCustom1d, daily),
            context,
        )
        // Dec 1 has only custom/once -> no PERFECT_DAYS or PERFECT_WEEKS; Dec 2 has daily MET -> 1 PERFECT_DAYS.
        assertThat(earned.filter { it.kind == AchievementKind.PERFECT_WEEKS }).isEmpty()
        val days = earned.filter { it.scope == AchievementScope.TOTAL && it.kind == AchievementKind.PERFECT_DAYS }
        assertThat(days.map { it.earnedDay }).containsExactly(dec1.plusDays(1))
    }
}
