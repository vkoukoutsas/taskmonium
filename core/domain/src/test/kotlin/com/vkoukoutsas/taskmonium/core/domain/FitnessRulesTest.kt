package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.ActivitySession
import com.vkoukoutsas.taskmonium.core.model.ActivityType
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.FitnessHour
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TimeRange
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** FIT-12 evaluation and FIT-14 texts: every goal example of the spec. */
class FitnessRulesTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val wednesday = LocalDate.of(2026, 12, 2)
    private val monday = wednesday.minusDays(2)

    private fun at(day: LocalDate, h: Int, m: Int = 0) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    private fun session(id: String, type: ActivityType, day: LocalDate, from: Int, to: Int, source: String = "watch") =
        ActivitySession(id, at(day, from), at(day, to), type, null, source, activeMillis = (to - from) * HOUR)

    private fun goal(target: RuleTarget.Fitness, amount: Int, period: RulePeriod = RulePeriod.Daily, id: Long = 1) =
        UsageRule(id, target, RuleType.MIN_GOAL, amount, period = period, uid = "u$id")

    private fun UsageRule.new() = copy(id = 0, uid = "")

    @Test
    fun `steps a day and a week, walking minutes, rides and any activity`() = runTest {
        val fitness = TestFitnessRepository()
        val rules = TestUsageRuleRepository()
        fitness.setHours(
            listOf(
                FitnessHour(FitnessMetric.STEPS, at(monday, 9), 9000.0),
                FitnessHour(FitnessMetric.STEPS, at(wednesday, 8), 3000.0),
                FitnessHour(FitnessMetric.STEPS, at(wednesday, 12), 1210.0),
            ),
        )
        fitness.setSessions(
            listOf(
                session("walk", ActivityType.WALKING, wednesday, 7, 8), // 60 min
                session("walk-app", ActivityType.WALKING, wednesday, 7, 8, source = "app"), // same walk, other app
                session("hike", ActivityType.HIKING, monday, 10, 12),
                session("ride", ActivityType.BIKING, monday, 17, 18),
                session("spin", ActivityType.BIKING_STATIONARY, wednesday, 6, 7),
            ),
        )
        rules.saveRule(goal(RuleTarget.Fitness(RuleMetric.STEPS), 8000).new())
        rules.saveRule(goal(RuleTarget.Fitness(RuleMetric.STEPS), 60_000, RulePeriod.Weekly).new())
        rules.saveRule(goal(RuleTarget.Fitness(RuleMetric.ACTIVITY_MINUTES, ActivityGroup.WALKING_HIKING), 30).new())
        rules.saveRule(
            goal(RuleTarget.Fitness(RuleMetric.ACTIVITY_SESSIONS, ActivityGroup.CYCLING), 3, RulePeriod.Weekly).new(),
        )
        rules.saveRule(goal(RuleTarget.Fitness(RuleMetric.ACTIVITY_MINUTES), 150, RulePeriod.Weekly).new())
        rules.saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60)) // not a fitness rule

        val clock = ClockSnapshot(at(wednesday, 15), zone)
        val progress = EvaluateFitnessRulesUseCase(fitness, rules, TestUserDataRepository())(clock).first()

        assertThat(progress).hasSize(5)
        assertThat(progress.map { it.used }).containsExactly(
            4210L, // today's steps
            13_210L, // Monday 9,000 + today
            60 * MINUTE, // the walk counted once though two apps recorded it
            2L, // Monday's ride + today's static bike
            (60 + 120 + 60 + 60) * MINUTE, // walk + hike + ride + spin
        ).inOrder()
        assertThat(progress.map { it.status }).containsExactly(
            RuleStatus.ON_TRACK,
            RuleStatus.ON_TRACK,
            RuleStatus.REACHED,
            RuleStatus.ON_TRACK,
            RuleStatus.REACHED,
        ).inOrder()
        assertThat(progress[1].perDayToGo).isEqualTo((60_000L - 13_210) / 5) // Wed..Sun
    }

    @Test
    fun `a day without step data is no data, not zero`() {
        val rule = goal(RuleTarget.Fitness(RuleMetric.STEPS), 8000)
        val window = DateWindow(wednesday, wednesday)
        val range = TimeRange(at(wednesday, 0), at(wednesday, 15), wednesday, wednesday)
        val empty = EvaluateFitnessRulesUseCase.evaluate(
            listOf(rule),
            mapOf(window to FitnessWindowData(range, emptyList(), emptyList())),
            wednesday,
        ).single()
        assertThat(empty.hasData).isFalse()
        assertThat(empty.used).isEqualTo(0)
        val walkGoal = goal(RuleTarget.Fitness(RuleMetric.ACTIVITY_MINUTES, ActivityGroup.WALKING_HIKING), 30)
        assertThat(
            EvaluateFitnessRulesUseCase.evaluate(
                listOf(walkGoal),
                mapOf(window to FitnessWindowData(range, emptyList(), emptyList())),
                wednesday,
            ).single().hasData,
        ).isTrue() // no walk yet is a real zero
    }

    @Test
    fun `pauses are not counted and partly overlapping recordings count their union`() {
        val walk = session("a", ActivityType.WALKING, wednesday, 7, 9).copy(activeMillis = 90 * MINUTE)
        val clusters = EvaluateFitnessRulesUseCase.clusters(listOf(walk), ActivityGroup.WALKING_HIKING)
        assertThat(clusters.single().activeMillisIn(at(wednesday, 0), at(wednesday, 23))).isEqualTo(90 * MINUTE)

        val first = session("x", ActivityType.BIKING, wednesday, 10, 12)
        val second = session("y", ActivityType.BIKING, wednesday, 11, 13, source = "app")
        val ride = EvaluateFitnessRulesUseCase.clusters(listOf(first, second), ActivityGroup.CYCLING).single()
        assertThat(ride.activeMillisIn(at(wednesday, 0), at(wednesday, 23))).isEqualTo(3 * HOUR)
        assertThat(ride.alsoRecordedBy).containsExactly("app")
    }

    // ---- FIT-14 texts ----

    private fun item(
        rule: UsageRule,
        used: Long,
        status: RuleStatus = RuleStatus.ON_TRACK,
        daysLeft: Int = 1,
        hasData: Boolean = true,
    ) = RuleProgressItem(
        RuleProgress(rule, used, status, rule.period.windowFor(wednesday), daysLeft, hasData),
        RuleTargetInfo(
            (rule.target as RuleTarget.Fitness).let {
                if (it.metric ==
                    RuleMetric.STEPS
                ) {
                    "Steps"
                } else {
                    it.group?.label ?: "Any activity"
                }
            },
        ),
    )

    private fun plan(vararg items: RuleProgressItem, celebrate: Boolean = false) = RuleNotificationPlanner.plan(
        items.toList(),
        LocalDateTime.of(wednesday, LocalTime.of(19, 0)),
        emptySet(),
        celebrate,
    )

    @Test
    fun `step reminders say how far and how long a walk it is`() {
        val steps = goal(RuleTarget.Fitness(RuleMetric.STEPS), 8000)
        val inProgress = plan(item(steps, 4210)).single()
        assertThat(inProgress.domain).isEqualTo(TrackingDomain.FITNESS)
        assertThat(inProgress.title).isEqualTo("Steps: 4,210 of 8,000")
        assertThat(inProgress.text).startsWith("3,790 steps to go, about 37 minutes of walking.")

        val low = plan(item(steps, 640)).single()
        assertThat(low.title).isEqualTo("Time for a walk")
        assertThat(low.text).startsWith("Only 640 steps so far today. Your goal is 8,000 steps.")

        val noData = plan(item(steps, 0, hasData = false)).single()
        assertThat(noData.text).isEqualTo("No steps in Health Connect yet today. Your goal is 8,000 steps.")

        val weekly = goal(RuleTarget.Fitness(RuleMetric.STEPS), 60_000, RulePeriod.Weekly)
        assertThat(plan(item(weekly, 24_000, daysLeft = 4)).single().text)
            .startsWith("36,000 steps to go, about 9,000 steps a day for 4 days.")
    }

    @Test
    fun `walk and ride reminders and the goal reached notification`() {
        val walk = goal(RuleTarget.Fitness(RuleMetric.ACTIVITY_MINUTES, ActivityGroup.WALKING_HIKING), 30)
        val notStarted = plan(item(walk, 0)).single()
        assertThat(notStarted.title).isEqualTo("Time for a walk")
        assertThat(notStarted.text).isEqualTo("No walk or hike in Health Connect yet today. Your goal is 30m.")
        assertThat(plan(item(walk, 20 * MINUTE)).single().title).isEqualTo("Walking & hiking: 20m of 30m")

        val rides = goal(RuleTarget.Fitness(RuleMetric.ACTIVITY_SESSIONS, ActivityGroup.CYCLING), 3, RulePeriod.Weekly)
        val twoOfThree = plan(item(rides, 2, daysLeft = 3)).single()
        assertThat(twoOfThree.title).isEqualTo("Cycling: 2 of 3 rides this week")
        assertThat(twoOfThree.text).startsWith("One more ride to go, 3 days left.")

        val reached = item(walk, 35 * MINUTE, RuleStatus.REACHED)
        assertThat(plan(reached)).isEmpty() // celebration off
        val celebration = plan(reached, celebrate = true).single()
        assertThat(celebration.kind).isEqualTo(RuleNotificationKind.GOAL_REACHED)
        assertThat(celebration.title).isEqualTo("Goal reached: Walking & hiking")
        assertThat(celebration.keys).containsExactly("u1|reached|$wednesday")
    }

    private companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
    }
}
