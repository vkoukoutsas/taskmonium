package com.vkoukoutsas.taskmonium.core.ui

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.Amounts
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.Durations
import com.vkoukoutsas.taskmonium.core.model.Msg
import com.vkoukoutsas.taskmonium.core.model.RepeatProgress
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.TextsHolder
import com.vkoukoutsas.taskmonium.core.model.amountSuffix
import com.vkoukoutsas.taskmonium.core.model.phrase
import com.vkoukoutsas.taskmonium.core.model.summary
import com.vkoukoutsas.taskmonium.core.model.text
import com.vkoukoutsas.taskmonium.core.model.windowPhrase
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale

/** I18N-01: the words built below the UI come from the resources, in English and in Greek. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ResourceTextsTest {
    private fun install() = TextsHolder.install(ResourceTexts { RuntimeEnvironment.getApplication().resources })

    @After
    fun tearDown() = TextsHolder.reset()

    @Test
    fun `English resources say what the built-in English says`() {
        val english = com.vkoukoutsas.taskmonium.core.model.EnglishTexts
        val samples = {
            listOf(
                Durations.format(0),
                Durations.format(30_000),
                Durations.format(45 * MIN),
                Durations.format(125 * MIN),
                Amounts.steps(1, Locale.US),
                Amounts.steps(8412, Locale.US),
                Amounts.sessions(1, ActivityGroup.CYCLING, Locale.US),
                Amounts.sessions(3, ActivityGroup.WALKING_HIKING, Locale.US),
                Amounts.sessions(2, null, Locale.US),
                Amounts.custom(1, RuleTarget.Custom(), Locale.US),
                Amounts.custom(3, RuleTarget.Custom(), Locale.US),
                Amounts.custom(8, RuleTarget.Custom(CustomKind.AMOUNT, "glasses"), Locale.US),
                RulePeriod.Weekly.amountSuffix(),
                RulePeriod.Daily.windowPhrase(),
                RulePeriod.Yearly.windowPhrase(),
                RuleRepeat(RepeatUnit.DAY, 5).phrase(RulePeriod.Weekly),
                RuleRepeat(RepeatUnit.WEEK, 1).phrase(RulePeriod.Monthly),
                RepeatProgress(RepeatUnit.DAY, done = 3, count = 5, left = 4).summary(RulePeriod.Weekly),
            )
        }
        TextsHolder.install(english)
        val builtIn = samples()
        install()
        assertThat(samples()).containsExactlyElementsIn(builtIn).inOrder()
    }

    @Test
    @Config(qualifiers = "el")
    fun `Greek resources give Greek durations, amounts and phrases`() {
        install()
        assertThat(Durations.format(125 * MIN)).isEqualTo("2ω 05λ")
        assertThat(Durations.format(45 * MIN)).isEqualTo("45λ")
        assertThat(Durations.format(30_000)).isEqualTo("<1λ")
        assertThat(Amounts.steps(1, Locale.US)).isEqualTo("1 βήμα")
        assertThat(Amounts.steps(8412, Locale.US)).isEqualTo("8,412 βήματα")
        assertThat(Amounts.sessions(3, ActivityGroup.CYCLING, Locale.US)).isEqualTo("3 βόλτες με ποδήλατο")
        assertThat(Amounts.custom(2, RuleTarget.Custom(), Locale.US)).isEqualTo("2 φορές")
        assertThat(Amounts.custom(8, RuleTarget.Custom(CustomKind.AMOUNT, "ποτήρια"), Locale.US))
            .isEqualTo("8 ποτήρια")
        assertThat(RulePeriod.Weekly.amountSuffix()).isEqualTo("την εβδομάδα")
        assertThat(RulePeriod.Monthly.windowPhrase()).isEqualTo("αυτόν τον μήνα")
        assertThat(RuleRepeat(RepeatUnit.DAY, 5).phrase(RulePeriod.Weekly)).isEqualTo("σε 5 ημέρες την εβδομάδα")
        assertThat(RepeatProgress(RepeatUnit.DAY, done = 3, count = 5, left = 4).summary(RulePeriod.Weekly))
            .isEqualTo("3 από 5 ημέρες · απομένουν 4 ημέρες")
    }

    @Test
    fun `every notification sentence has an English string equal to its template`() {
        val texts = ResourceTexts { RuntimeEnvironment.getApplication().resources }
        val res = RuntimeEnvironment.getApplication().resources
        Msg.entries.forEach { msg ->
            val id = texts.messageId(msg)
            assertWithMessage("msg_" + msg.name.lowercase()).that(id).isNotEqualTo(0)
            val asTemplate = POSITIONAL.replace(res.getString(id)) { "{" + (it.groupValues[1].toInt() - 1) + "}" }
            assertWithMessage(msg.name).that(asTemplate).isEqualTo(msg.english)
        }
    }

    @Test
    @Config(qualifiers = "el")
    fun `every notification sentence has a Greek string with the same arguments`() {
        val texts = ResourceTexts { RuntimeEnvironment.getApplication().resources }
        val res = RuntimeEnvironment.getApplication().resources
        Msg.entries.forEach { msg ->
            val greek = res.getString(texts.messageId(msg))
            val englishArgs = Msg.PLACEHOLDER.findAll(msg.english).map { it.groupValues[1].toInt() + 1 }.toSet()
            val greekArgs = POSITIONAL.findAll(greek).map { it.groupValues[1].toInt() }.toSet()
            assertWithMessage(msg.name).that(greekArgs).isEqualTo(englishArgs)
        }
        install()
        assertThat(Msg.LIMIT_REACHED_TITLE.text("YouTube")).isEqualTo("Το όριο εξαντλήθηκε: YouTube")
        assertThat(TextsHolder.current.days(4)).isEqualTo("4 ημέρες")
        assertThat(TextsHolder.current.minutes(1)).isEqualTo("1 λεπτό")
    }

    @Test
    fun `English notification sentences match the built-in ones`() {
        install()
        assertThat(Msg.PACE_DAYS.text("1h 05m", TextsHolder.current.days(4))).isEqualTo("about 1h 05m a day for 4 days")
        assertThat(Msg.NOT_STARTED_DAILY.text("German", "30m", "Go!"))
            .isEqualTo("You haven't started German today. Your goal is 30m. Go!")
        assertThat(TextsHolder.current.minutes(40)).isEqualTo("40 minutes")
    }

    private companion object {
        const val MIN = 60_000L

        /** `%1$s`, `%2$s`, ... */
        val POSITIONAL = Regex("""%(\d)\$[sd]""")
    }
}
