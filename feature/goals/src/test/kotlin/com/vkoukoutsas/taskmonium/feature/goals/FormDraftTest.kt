package com.vkoukoutsas.taskmonium.feature.goals

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/** REV-25: an unsaved editor form is packed into the saved state and read back unchanged. */
class FormDraftTest {
    private val dec1 = LocalDate.of(2026, 12, 1)

    /** A backslash, the separator and a NUL: what the packing has to escape. */
    private val awkward = String(charArrayOf('a', '\\', 'b', '\u001F', 'c', '\u0000', 'd', '\n'))

    private fun roundTrip(form: RuleForm) = FormDraft.decodeRuleForm(FormDraft.encode(form))

    @Test
    fun `every kind of target and period of a goal form reads back as it was`() {
        val targets = listOf(
            null,
            RuleTarget.App("com.example.app"),
            RuleTarget.CategoryTarget(7),
            RuleTarget.TotalScreenTime,
            RuleTarget.NoTarget,
            RuleTarget.Fitness(RuleMetric.STEPS),
            RuleTarget.Fitness(RuleMetric.ACTIVITY_MINUTES, ActivityGroup.CYCLING),
            RuleTarget.Custom(CustomKind.AMOUNT, unit = "glasses", step = 2, icon = "💧"),
            RuleTarget.Custom(),
        )
        val periods = listOf(
            RulePeriod.Daily,
            RulePeriod.Weekly,
            RulePeriod.Monthly,
            RulePeriod.Yearly,
            RulePeriod.Custom(dec1, dec1.plusDays(9)),
            RulePeriod.Once(dec1, null),
            RulePeriod.Once(dec1, dec1.plusDays(3)),
        )
        targets.forEach { target ->
            val form = RuleForm(target, RuleType.MIN_GOAL, amount = 45, period = RulePeriod.Weekly)
            assertThat(roundTrip(form)).isEqualTo(form)
        }
        periods.forEach { period ->
            val form = RuleForm(RuleTarget.TotalScreenTime, period = period)
            assertThat(roundTrip(form)).isEqualTo(form)
        }
    }

    @Test
    fun `days, reminder, repeat and awkward text survive`() {
        val form = RuleForm(
            target = RuleTarget.Custom(CustomKind.AMOUNT, unit = awkward),
            type = RuleType.MIN_GOAL,
            amount = 3,
            days = setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
            enabled = false,
            period = RulePeriod.Weekly,
            name = "Read: " + awkward + " every day ✓",
            reminderMinute = 8 * 60,
            repeat = RuleRepeat(RepeatUnit.DAY, 4),
        )
        assertThat(roundTrip(form)).isEqualTo(form)
        assertThat(roundTrip(form.copy(days = emptySet(), name = "", reminderMinute = null, repeat = null)))
            .isEqualTo(form.copy(days = emptySet(), name = "", reminderMinute = null, repeat = null))
    }

    @Test
    fun `a combined form reads back with one part, two parts or none`() {
        val full = CombinedForm(
            partUids = listOf("uid-1", "uid-2"),
            period = RulePeriod.Once(dec1, dec1.plusDays(2)),
            days = setOf(DayOfWeek.SATURDAY),
            name = "Either ride or walk",
            enabled = false,
            repeat = RuleRepeat(RepeatUnit.WEEK, 2),
        )
        assertThat(FormDraft.decodeCombinedForm(FormDraft.encode(full))).isEqualTo(full)
        listOf(emptyList(), listOf("only")).forEach { parts ->
            val form = CombinedForm(partUids = parts)
            assertThat(FormDraft.decodeCombinedForm(FormDraft.encode(form))).isEqualTo(form)
        }
    }

    @Test
    fun `text that is not a draft opens the editor as saved instead of crashing`() {
        assertThat(FormDraft.decodeRuleForm("")).isNull()
        assertThat(FormDraft.decodeRuleForm("garbage")).isNull()
        assertThat(FormDraft.decodeCombinedForm("a\u001Fb")).isNull()
        // A draft of one editor is not a draft of the other.
        assertThat(FormDraft.decodeCombinedForm(FormDraft.encode(RuleForm(null)))).isNull()
        assertThat(FormDraft.decodeRuleForm(FormDraft.encode(CombinedForm()))).isNull()
    }
}
