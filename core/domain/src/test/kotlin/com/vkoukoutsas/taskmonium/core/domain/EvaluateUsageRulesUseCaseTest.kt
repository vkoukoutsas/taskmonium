package com.vkoukoutsas.taskmonium.core.domain

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.RetainedDailyTotal
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.testing.repository.TestTrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

class EvaluateUsageRulesUseCaseTest {
    private val monday = LocalDate.of(2026, 11, 30)
    private val apps = listOf(
        usage("insta", "Instagram", category = SOCIAL, minutes = 25),
        usage("tok", "TikTok", category = SOCIAL, minutes = 20),
        usage("duo", "Duolingo", minutes = 5),
    )

    @Test
    fun `REV-05 an end-of-day clock reaches the next midnight, a running clock stops at now`() {
        val zone = ZoneId.of("Europe/Berlin")
        val window = DateWindow(monday, monday)
        val midnight = monday.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        val ended = window.rangeUntil(endOfDayClock(monday, zone))
        assertThat(ended.toMillis).isEqualTo(midnight) // [start, next midnight): nothing of the day is cut off
        assertThat(ended.lastDay).isEqualTo(monday)
        assertThat(endOfDayClock(monday, zone).today).isEqualTo(monday)

        val noon = monday.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        assertThat(window.rangeUntil(ClockSnapshot(noon, zone)).toMillis).isEqualTo(noon)
        // A clock already in the next day still ends the window at its midnight.
        assertThat(window.rangeUntil(ClockSnapshot(midnight + 5, zone)).toMillis).isEqualTo(midnight)
    }

    @Test
    fun `DNT-08 Other counts toward total screen time only, for the window's recorded days`() = runTest {
        val zone = ZoneId.of("UTC")
        fun at(h: Int, m: Int = 0) = monday.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
        val usageRepository = TestUsageRepository().apply {
            setApps(listOf(TrackedApp("duo", "Duolingo", categoryId = LEARNING)))
            setSessions(listOf(UsageSession("duo", at(9), at(9, 10), monday)))
        }
        val rules = TestUsageRuleRepository().apply {
            saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60))
            saveRule(UsageRule(0, RuleTarget.CategoryTarget(LEARNING), RuleType.MIN_GOAL, 60))
            saveRule(UsageRule(0, RuleTarget.App("duo"), RuleType.MIN_GOAL, 60))
        }
        val policies = TestTrackingPolicyRepository().apply {
            retained.value = listOf(
                RetainedDailyTotal("game", monday, minutes(40)),
                RetainedDailyTotal("game", monday.minusDays(1), minutes(99)),
            )
        }
        EvaluateUsageRulesUseCase(usageRepository, rules, TestUserDataRepository(), policies)(
            ClockSnapshot(at(15), zone),
        ).test {
            assertThat(awaitItem().map { it.used }).containsExactly(minutes(50), minutes(10), minutes(10)).inOrder()
            cancelAndIgnoreRemainingEvents()
        }
    }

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
            rule(RuleTarget.CategoryTarget(SOCIAL), RuleType.MAX_GOAL, 60),
            rule(RuleTarget.TotalScreenTime, RuleType.LIMIT, 120),
        )
        assertThat(result.map { it.used }).containsExactly(minutes(45), minutes(50)).inOrder()
    }

    @Test
    fun `min goal is reached only at or above target`() {
        val result = evaluate(
            rule(RuleTarget.App("duo"), RuleType.MIN_GOAL, 15),
            rule(RuleTarget.App("duo"), RuleType.MIN_GOAL, 5),
        )
        assertThat(result.map { it.status }).containsExactly(RuleStatus.ON_TRACK, RuleStatus.REACHED).inOrder()
        assertThat(result.first().remaining).isEqualTo(minutes(10))
    }

    @Test
    fun `rules for other weekdays are not active and disabled rules are paused`() {
        val result = evaluate(
            rule(RuleTarget.App("insta"), RuleType.LIMIT, 10, days = setOf(DayOfWeek.SATURDAY)),
            rule(RuleTarget.App("insta"), RuleType.LIMIT, 10).copy(enabled = false),
            rule(RuleTarget.NoTarget, RuleType.LIMIT, 10).copy(enabled = false),
        )
        assertThat(result.map { it.status })
            .containsExactly(RuleStatus.NOT_ACTIVE_TODAY, RuleStatus.PAUSED, RuleStatus.PAUSED).inOrder()
        assertThat(result.last().used).isEqualTo(0)
    }

    // ---- GOAL-09: overlapping app, category and total rules are independent ----

    @Test
    fun `overlapping app, category and total limits count the same minutes independently`() {
        val rules = listOf(
            rule(RuleTarget.App("insta"), RuleType.LIMIT, 20),
            rule(RuleTarget.CategoryTarget(SOCIAL), RuleType.LIMIT, 60),
            rule(RuleTarget.TotalScreenTime, RuleType.LIMIT, 180),
        )
        val morning = listOf(
            usage("insta", "Instagram", category = SOCIAL, minutes = 15),
            usage("whatsapp", "WhatsApp", category = SOCIAL, minutes = 30),
        )
        val first = EvaluateUsageRulesUseCase.evaluate(rules, morning, monday)
        assertThat(first.map { it.used }).containsExactly(minutes(15), minutes(45), minutes(45)).inOrder()
        assertThat(
            first.map {
                it.status
            },
        ).containsExactly(RuleStatus.ON_TRACK, RuleStatus.ON_TRACK, RuleStatus.ON_TRACK)

        // Two more minutes of Instagram: the app limit warns (85 %), Social (47/60 = 78 %) is still on track.
        val later = listOf(
            usage("insta", "Instagram", category = SOCIAL, minutes = 17),
            usage("whatsapp", "WhatsApp", category = SOCIAL, minutes = 30),
        )
        assertThat(EvaluateUsageRulesUseCase.evaluate(rules, later, monday).map { it.status })
            .containsExactly(RuleStatus.WARNING, RuleStatus.ON_TRACK, RuleStatus.ON_TRACK).inOrder()
    }

    @Test
    fun `a good category above a minimum and a bad category under a limit, side by side`() {
        // German learning >= 2 h, Duolingo >= 5 min, Entertainment <= 1 h.
        val rules = listOf(
            rule(RuleTarget.CategoryTarget(LEARNING), RuleType.MIN_GOAL, 120),
            rule(RuleTarget.App("duo"), RuleType.MIN_GOAL, 5),
            rule(RuleTarget.CategoryTarget(ENTERTAINMENT), RuleType.LIMIT, 60),
        )
        val day = listOf(
            usage("duo", "Duolingo", category = LEARNING, minutes = 30),
            usage("dw", "DW Learn German", category = LEARNING, minutes = 95),
            usage("yt", "YouTube", category = ENTERTAINMENT, minutes = 50),
        )
        val result = EvaluateUsageRulesUseCase.evaluate(rules, day, monday)
        assertThat(result.map { it.status })
            .containsExactly(RuleStatus.REACHED, RuleStatus.REACHED, RuleStatus.WARNING).inOrder()
        assertThat(result.map { it.used }).containsExactly(minutes(125), minutes(30), minutes(50)).inOrder()
    }

    @Test
    fun `thresholds are inclusive to the millisecond`() {
        val limit = rule(RuleTarget.App("x"), RuleType.LIMIT, 10)
        val goal = rule(RuleTarget.App("x"), RuleType.MIN_GOAL, 10)
        fun status(rule: UsageRule, used: Long) = EvaluateUsageRulesUseCase.status(rule, used, monday)
        assertThat(status(limit, minutes(8) - 1)).isEqualTo(RuleStatus.ON_TRACK)
        assertThat(status(limit, minutes(8))).isEqualTo(RuleStatus.WARNING)
        assertThat(status(limit, minutes(10) - 1)).isEqualTo(RuleStatus.WARNING)
        assertThat(status(limit, minutes(10))).isEqualTo(RuleStatus.EXCEEDED)
        assertThat(status(limit.copy(type = RuleType.MAX_GOAL), minutes(10))).isEqualTo(RuleStatus.EXCEEDED)
        assertThat(status(goal, minutes(10) - 1)).isEqualTo(RuleStatus.ON_TRACK)
        assertThat(status(goal, minutes(10))).isEqualTo(RuleStatus.REACHED)
    }

    @Test
    fun `evaluates the viewing-zone day of the clock, hidden apps excluded`() = runTest {
        val zone = ZoneId.of("Europe/Berlin")
        fun at(day: LocalDate, h: Int, m: Int = 0) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
        val usageRepository = TestUsageRepository().apply {
            setApps(
                listOf(
                    TrackedApp("yt", "YouTube", categoryId = ENTERTAINMENT),
                    TrackedApp("hidden", "Hidden", categoryId = ENTERTAINMENT, isExcluded = true),
                ),
            )
            setSessions(
                listOf(
                    UsageSession("yt", at(monday.minusDays(1), 23, 30), at(monday, 0, 20), monday.minusDays(1)),
                    UsageSession("yt", at(monday, 9), at(monday, 9, 30), monday),
                    UsageSession("hidden", at(monday, 10), at(monday, 11), monday),
                ),
            )
        }
        val rules = TestUsageRuleRepository().apply {
            saveRule(rule(RuleTarget.CategoryTarget(ENTERTAINMENT), RuleType.LIMIT, 60))
        }
        EvaluateUsageRulesUseCase(
            usageRepository,
            rules,
            TestUserDataRepository(),
            TestTrackingPolicyRepository(),
        )(ClockSnapshot(at(monday, 15), zone)).test {
            val progress = awaitItem().single()
            assertThat(progress.used).isEqualTo(minutes(50)) // 20 min after midnight + 30, hidden left out
            assertThat(progress.status).isEqualTo(RuleStatus.WARNING)
        }
    }

    // ---- Periods: a low daily goal next to a higher weekly one ----

    @Test
    fun `a weekly goal sums the week so far and spreads what's left over the remaining days`() = runTest {
        val zone = ZoneId.of("Europe/Berlin")
        val wednesday = monday.plusDays(2)
        fun at(day: LocalDate, h: Int, m: Int = 0) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
        val usageRepository = TestUsageRepository().apply {
            setApps(listOf(TrackedApp("duo", "Duolingo", categoryId = LEARNING)))
            setSessions(
                listOf(
                    UsageSession("duo", at(monday.minusDays(1), 9), at(monday.minusDays(1), 12), monday.minusDays(1)),
                    UsageSession("duo", at(monday, 9), at(monday, 10), monday), // 60
                    UsageSession("duo", at(monday.plusDays(1), 9), at(monday.plusDays(1), 9, 30), monday.plusDays(1)),
                    UsageSession("duo", at(wednesday, 8), at(wednesday, 8, 10), wednesday), // 10 today
                ),
            )
        }
        val rules = TestUsageRuleRepository().apply {
            saveRule(UsageRule(0, RuleTarget.CategoryTarget(LEARNING), RuleType.MIN_GOAL, 15)) // daily, low
            saveRule(
                UsageRule(0, RuleTarget.CategoryTarget(LEARNING), RuleType.MIN_GOAL, 600, period = RulePeriod.Weekly),
            )
            saveRule(
                UsageRule(
                    0,
                    RuleTarget.CategoryTarget(LEARNING),
                    RuleType.MIN_GOAL,
                    300,
                    period = RulePeriod.Custom(monday.plusDays(7), monday.plusDays(20)),
                ),
            )
        }
        EvaluateUsageRulesUseCase(usageRepository, rules, TestUserDataRepository(), TestTrackingPolicyRepository())(
            ClockSnapshot(at(wednesday, 15), zone),
        ).test {
            val (daily, weekly, upcoming) = awaitItem()
            assertThat(daily.used).isEqualTo(minutes(10))
            assertThat(daily.status).isEqualTo(RuleStatus.ON_TRACK)
            assertThat(weekly.used).isEqualTo(minutes(100)) // Mon 60 + Tue 30 + Wed 10, Sunday before excluded
            assertThat(weekly.daysLeft).isEqualTo(5)
            assertThat(weekly.perDayToGo).isEqualTo(minutes(100)) // 500 left over 5 days
            assertThat(weekly.window).isEqualTo(DateWindow(monday, monday.plusDays(6)))
            assertThat(upcoming.status).isEqualTo(RuleStatus.NOT_ACTIVE_TODAY)
            assertThat(upcoming.window).isNull()
        }
    }

    private fun evaluate(vararg rules: UsageRule) = EvaluateUsageRulesUseCase.evaluate(rules.toList(), apps, monday)

    private fun rule(
        target: RuleTarget,
        type: RuleType,
        minutes: Int,
        days: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    ) = UsageRule(id = 0, target = target, type = type, amount = minutes, activeDays = days)

    private fun usage(pkg: String, label: String, category: Long? = null, minutes: Int) =
        AppUsage(TrackedApp(pkg, label, categoryId = category), minutes(minutes), 1, 0)

    private fun minutes(m: Int) = m * 60_000L

    private companion object {
        const val SOCIAL = 1L
        const val LEARNING = 2L
        const val ENTERTAINMENT = 3L
    }
}
