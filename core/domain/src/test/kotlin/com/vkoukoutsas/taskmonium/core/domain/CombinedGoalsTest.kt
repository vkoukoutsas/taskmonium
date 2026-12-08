package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.CombinedGoalTexts
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProblem
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.combinedPartProblems
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale

/** CMB-01…04: combined goals ("5,000 steps or a ride"), measured from their parts. */
class CombinedGoalsTest {
    private val today = LocalDate.of(2026, 12, 2) // Wednesday
    private val steps = UsageRule(1, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 5000, uid = "steps")
    private val ride = UsageRule(
        2,
        RuleTarget.Fitness(RuleMetric.ACTIVITY_SESSIONS, ActivityGroup.CYCLING),
        RuleType.MIN_GOAL,
        1,
        uid = "ride",
        period = RulePeriod.Weekly, // its own period: ignored inside the combined goal (C8)
    )
    private val either = UsageRule(
        3,
        RuleTarget.Combined(listOf("steps", "ride")),
        RuleType.MIN_GOAL,
        UsageRule.COMBINED_AMOUNT,
        uid = "either",
    )

    private fun part(rule: UsageRule, used: Long, status: RuleStatus, hasData: Boolean = true) =
        RuleProgress(rule, used, status, DateWindow(today, today), hasData = hasData)

    @Test
    fun `parts are measured over the combined goal's window and weekdays, with ids of their own`() {
        val weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)
        val dated = either.copy(period = RulePeriod.Once(today, today), activeDays = weekdays)
        val parts = EvaluateCombinedGoalsUseCase.measuredParts(
            0,
            dated,
            mapOf("steps" to steps, "ride" to ride.copy(enabled = false, archivedAt = 5)),
        )

        assertThat(parts.map { it.id }).containsExactly(-1L, -2L).inOrder()
        assertThat(parts.map { it.period }.toSet()).containsExactly(RulePeriod.Custom(today, today))
        assertThat(parts.all { it.activeDays == weekdays && it.enabled && !it.isArchived }).isTrue()
        assertThat(parts.map { it.amount }).containsExactly(5000, 1).inOrder() // each keeps its own amount
        // A missing part is left out; the next goal's ids don't collide.
        assertThat(EvaluateCombinedGoalsUseCase.measuredParts(1, either, mapOf("ride" to ride)).single().id)
            .isEqualTo(-4L)
    }

    @Test
    fun `either part met reaches the goal, otherwise it shows the closest measured part`() {
        val met = EvaluateCombinedGoalsUseCase.progressOf(
            either,
            listOf(part(steps, 3200, RuleStatus.ON_TRACK), part(ride, 1, RuleStatus.REACHED)),
            DateWindow(today, today),
            today,
        )
        assertThat(met.status).isEqualTo(RuleStatus.REACHED)
        assertThat(met.used).isEqualTo(100)
        assertThat(met.metPart?.rule).isEqualTo(ride)

        val closest = EvaluateCombinedGoalsUseCase.progressOf(
            either,
            listOf(part(steps, 4000, RuleStatus.ON_TRACK), part(ride, 0, RuleStatus.ON_TRACK)),
            DateWindow(today, today),
            today,
        )
        assertThat(closest.status).isEqualTo(RuleStatus.ON_TRACK)
        assertThat(closest.used).isEqualTo(80)
        assertThat(closest.closestPart?.rule).isEqualTo(steps)
    }

    @Test
    fun `a part without data is not measured, never zero, and nothing measured means no data`() {
        val oneMeasured = EvaluateCombinedGoalsUseCase.progressOf(
            either,
            listOf(part(steps, 0, RuleStatus.ON_TRACK, hasData = false), part(ride, 0, RuleStatus.ON_TRACK)),
            DateWindow(today, today),
            today,
        )
        assertThat(oneMeasured.hasData).isTrue()
        assertThat(oneMeasured.closestPart?.rule).isEqualTo(ride)

        val none = EvaluateCombinedGoalsUseCase.progressOf(
            either,
            listOf(part(steps, 0, RuleStatus.ON_TRACK, hasData = false)),
            DateWindow(today, today),
            today,
        )
        assertThat(none.hasData).isFalse()
        assertThat(none.used).isEqualTo(0)
    }

    @Test
    fun `a dated goal waits for its day, runs on it and is missed after it`() {
        val day = today.plusDays(1)
        val dated = either.copy(period = RulePeriod.Once(day, day))
        val window = { at: LocalDate -> EvaluateCombinedGoalsUseCase.windowOf(dated, at) }
        assertThat(window(today)).isNull()
        assertThat(EvaluateCombinedGoalsUseCase.status(dated, false, window(today), today))
            .isEqualTo(RuleStatus.NOT_ACTIVE_TODAY)
        assertThat(EvaluateCombinedGoalsUseCase.status(dated, false, window(day), day)).isEqualTo(RuleStatus.ON_TRACK)
        val after = day.plusDays(1)
        assertThat(window(after)).isEqualTo(DateWindow(day, day))
        assertThat(EvaluateCombinedGoalsUseCase.status(dated, false, window(after), after))
            .isEqualTo(RuleStatus.NOT_ACTIVE_TODAY)
        assertThat(EvaluateCombinedGoalsUseCase.status(dated, true, window(after), after))
            .isEqualTo(RuleStatus.REACHED)
        assertThat(EvaluateCombinedGoalsUseCase.status(dated.copy(enabled = false), true, window(day), day))
            .isEqualTo(RuleStatus.PAUSED)
    }

    @Test
    fun `evaluate matches part progress by measured id, in the goals' order`() {
        val other = either.copy(id = 4, uid = "other", target = RuleTarget.Combined(listOf("ride", "steps")))
        val result = EvaluateCombinedGoalsUseCase.evaluate(
            listOf(either, other),
            listOf(
                part(steps.copy(id = -1), 5000, RuleStatus.REACHED),
                part(ride.copy(id = -2), 0, RuleStatus.ON_TRACK),
                part(ride.copy(id = -3), 0, RuleStatus.ON_TRACK),
                part(steps.copy(id = -4), 1000, RuleStatus.ON_TRACK),
            ),
            today,
        )
        assertThat(result.map { it.status }).containsExactly(RuleStatus.REACHED, RuleStatus.ON_TRACK).inOrder()
        assertThat(result[1].used).isEqualTo(20)
    }

    @Test
    fun `only at-least goals that are valid on their own can be parts`() {
        assertThat(combinedPartProblems(listOf(steps, ride))).isEmpty()
        val limit = UsageRule(5, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60, uid = "limit")
        assertThat(combinedPartProblems(listOf(steps, limit))).containsExactly(RuleProblem.INVALID_PARTS)
        assertThat(combinedPartProblems(listOf(steps, null))).containsExactly(RuleProblem.INVALID_PARTS)
        assertThat(combinedPartProblems(listOf(steps, either))).containsExactly(RuleProblem.INVALID_PARTS)
        val repeating = steps.copy(
            period = RulePeriod.Weekly,
            repeat = RuleRepeat(RepeatUnit.DAY, 5),
        )
        assertThat(combinedPartProblems(listOf(repeating, ride))).containsExactly(RuleProblem.INVALID_PARTS)
        assertThat(either.copy(type = RuleType.LIMIT).problems()).contains(RuleProblem.UNSUPPORTED_TYPE)
        assertThat(either.copy(target = RuleTarget.Combined(listOf("steps"))).problems())
            .contains(RuleProblem.INVALID_PARTS)
        assertThat(either.copy(target = RuleTarget.Combined(listOf("steps")), enabled = false).problems()).isEmpty()
    }

    @Test
    fun `texts read as one goal`() {
        val locale = Locale.UK
        assertThat(CombinedGoalTexts.part(steps, "Steps", locale)).isEqualTo("5,000 steps")
        assertThat(CombinedGoalTexts.part(ride, "Cycling", locale)).isEqualTo("a ride")
        assertThat(CombinedGoalTexts.goal(listOf("5,000 steps", "a ride"), RulePeriod.Daily, locale))
            .isEqualTo("5,000 steps or a ride today")
    }

    // ---- Reminders (C7) ----

    private fun item(progress: RuleProgress, name: String = "x") = RuleProgressItem(progress, RuleTargetInfo(name))

    @Test
    fun `GOAL-08 a reached combined goal is celebrated with the part that did it`() {
        val met = EvaluateCombinedGoalsUseCase.progressOf(
            either,
            listOf(part(steps, 3200, RuleStatus.ON_TRACK), part(steps.copy(uid = "s2"), 6100, RuleStatus.REACHED)),
            DateWindow(today, today),
            today,
        )
        val now = LocalDateTime.of(today, LocalTime.of(12, 0))
        val reached = item(met, "Move today")
        assertThat(RuleNotificationPlanner.plan(listOf(reached), now, emptySet())).isEmpty() // switch off
        val note = RuleNotificationPlanner.plan(listOf(reached), now, emptySet(), celebrateGoals = true).single()
        assertThat(note.kind).isEqualTo(RuleNotificationKind.GOAL_REACHED)
        assertThat(note.title).isEqualTo("Goal reached: Move today")
        assertThat(note.text).isEqualTo("6,100 steps today. Nice walk!")
    }

    @Test
    fun `a combined goal mutes its parts' reminders and reminds once a day itself`() {
        val now = LocalDateTime.of(today, LocalTime.of(19, 0))
        val stepsItem = item(part(steps, 1000, RuleStatus.ON_TRACK), "Steps")
        val combinedItem = item(
            EvaluateCombinedGoalsUseCase.progressOf(
                either,
                listOf(part(steps, 1000, RuleStatus.ON_TRACK)),
                DateWindow(today, today),
                today,
            ),
        )

        assertThat(RuleNotificationPlanner.mutedParts(listOf(stepsItem, combinedItem))).containsExactly("steps", "ride")
        val planned = RuleNotificationPlanner.plan(listOf(stepsItem, combinedItem), now, emptySet())
        assertThat(planned.map { it.ruleId }).containsExactly(either.id)
        assertThat(planned.single().keys).containsExactly("either|remind|$today")
        assertThat(planned.single().text).contains("Either one does it.")
        // Paused, the combined goal neither reminds nor mutes.
        val paused = item(combinedItem.progress.copy(rule = either.copy(enabled = false), status = RuleStatus.PAUSED))
        assertThat(RuleNotificationPlanner.plan(listOf(stepsItem, paused), now, emptySet()).map { it.ruleId })
            .containsExactly(steps.id)
    }
}
