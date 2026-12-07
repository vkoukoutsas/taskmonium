package com.vkoukoutsas.taskmonium.feature.goals

import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * REV-25: the editors keep their unsaved form in the `SavedStateHandle`, so a process death (the system took the app
 * while the user was in another one) does not lose what was typed. The handle takes plain values, so a form is packed
 * into one string: fields separated by [SEP], null written as [NULL], text escaped. Anything that does not read back
 * gives null and the editor opens as saved.
 */
@Suppress("TooManyFunctions", "MagicNumber") // a codec: field positions of the packed text, encode and decode pairs
internal object FormDraft {
    const val KEY_RULE_DRAFT = "ruleDraft"
    const val KEY_COMBINED_DRAFT = "combinedDraft"

    private const val SEP = '\u001F'
    private const val NULL = "\u0000"
    private const val ESC = '\\'
    private const val ESC_SEP = 's'
    private const val ESC_NULL = '0'

    fun encode(form: RuleForm): String = pack(
        form.target?.let(::encodeTarget),
        form.type.name,
        form.amount.toString(),
        encodeDays(form.days),
        form.enabled.toString(),
        encodePeriod(form.period),
        form.name,
        form.reminderMinute?.toString(),
        form.repeat?.let(::encodeRepeat),
    )

    fun decodeRuleForm(text: String): RuleForm? = runCatching {
        val f = unpack(text, RULE_FIELDS)
        RuleForm(
            target = f[0]?.let(::decodeTarget),
            type = RuleType.valueOf(requireNotNull(f[1])),
            amount = requireNotNull(f[2]).toInt(),
            days = decodeDays(requireNotNull(f[3])),
            enabled = requireNotNull(f[4]).toBooleanStrict(),
            period = decodePeriod(requireNotNull(f[5])),
            name = requireNotNull(f[6]),
            reminderMinute = f[7]?.toInt(),
            repeat = f[8]?.let(::decodeRepeat),
        )
    }.getOrNull()

    fun encode(form: CombinedForm): String = pack(
        pack(*form.partUids.toTypedArray()),
        encodePeriod(form.period),
        encodeDays(form.days),
        form.name,
        form.enabled.toString(),
        form.repeat?.let(::encodeRepeat),
    )

    fun decodeCombinedForm(text: String): CombinedForm? = runCatching {
        val f = unpack(text, COMBINED_FIELDS)
        val parts = requireNotNull(f[0])
        CombinedForm(
            partUids = if (parts.isEmpty()) emptyList() else unpackAll(parts).map { requireNotNull(it) },
            period = decodePeriod(requireNotNull(f[1])),
            days = decodeDays(requireNotNull(f[2])),
            name = requireNotNull(f[3]),
            enabled = requireNotNull(f[4]).toBooleanStrict(),
            repeat = f[5]?.let(::decodeRepeat),
        )
    }.getOrNull()

    private const val RULE_FIELDS = 9
    private const val COMBINED_FIELDS = 6

    private fun encodeTarget(target: RuleTarget): String = when (target) {
        is RuleTarget.App -> pack("app", target.packageName)
        is RuleTarget.CategoryTarget -> pack("category", target.categoryId.toString())
        RuleTarget.TotalScreenTime -> pack("total")
        RuleTarget.NoTarget -> pack("none")
        is RuleTarget.Fitness -> pack("fitness", target.metric.name, target.group?.name)
        is RuleTarget.Custom -> pack("custom", target.kind.name, target.unit, target.step.toString(), target.icon)
        is RuleTarget.Combined -> pack("combined", *target.partUids.toTypedArray())
    }

    private fun decodeTarget(text: String): RuleTarget {
        val f = unpackAll(text)
        return when (requireNotNull(f[0])) {
            "app" -> RuleTarget.App(requireNotNull(f[1]))

            "category" -> RuleTarget.CategoryTarget(requireNotNull(f[1]).toLong())

            "total" -> RuleTarget.TotalScreenTime

            "none" -> RuleTarget.NoTarget

            "fitness" -> RuleTarget.Fitness(RuleMetric.valueOf(requireNotNull(f[1])), f[2]?.let(ActivityGroup::valueOf))

            "custom" -> RuleTarget.Custom(
                kind = CustomKind.valueOf(requireNotNull(f[1])),
                unit = f[2],
                step = requireNotNull(f[3]).toInt(),
                icon = f[4],
            )

            "combined" -> RuleTarget.Combined(f.drop(1).map { requireNotNull(it) })

            else -> error("Unknown target")
        }
    }

    private fun encodePeriod(period: RulePeriod): String = when (period) {
        RulePeriod.Daily -> pack("daily")
        RulePeriod.Weekly -> pack("weekly")
        RulePeriod.Monthly -> pack("monthly")
        RulePeriod.Yearly -> pack("yearly")
        is RulePeriod.Custom -> pack("custom", period.start.toString(), period.end.toString())
        is RulePeriod.Once -> pack("once", period.start.toString(), period.due?.toString())
    }

    private fun decodePeriod(text: String): RulePeriod {
        val f = unpackAll(text)
        return when (requireNotNull(f[0])) {
            "daily" -> RulePeriod.Daily
            "weekly" -> RulePeriod.Weekly
            "monthly" -> RulePeriod.Monthly
            "yearly" -> RulePeriod.Yearly
            "custom" -> RulePeriod.Custom(LocalDate.parse(f[1]), LocalDate.parse(f[2]))
            "once" -> RulePeriod.Once(LocalDate.parse(f[1]), f[2]?.let(LocalDate::parse))
            else -> error("Unknown period")
        }
    }

    private fun encodeRepeat(repeat: RuleRepeat): String = pack(repeat.unit.name, repeat.count.toString())

    private fun decodeRepeat(text: String): RuleRepeat {
        val f = unpackAll(text)
        return RuleRepeat(RepeatUnit.valueOf(requireNotNull(f[0])), requireNotNull(f[1]).toInt())
    }

    private fun encodeDays(days: Set<DayOfWeek>): String = days.sorted().joinToString(",") { it.name }

    private fun decodeDays(text: String): Set<DayOfWeek> =
        if (text.isEmpty()) emptySet() else text.split(',').map { DayOfWeek.valueOf(it) }.toSet()

    private fun pack(vararg fields: String?): String = fields.joinToString(SEP.toString()) { field ->
        field?.replace("$ESC", "$ESC$ESC")?.replace("$SEP", "$ESC$ESC_SEP")?.replace(NULL, "$ESC$ESC_NULL") ?: NULL
    }

    private fun unpack(text: String, expected: Int): List<String?> = unpackAll(text).also {
        require(it.size == expected) { "Not a draft" }
    }

    private fun unpackAll(text: String): List<String?> = text.split(SEP).map { field ->
        if (field == NULL) null else unescape(field)
    }

    private fun unescape(field: String): String {
        val out = StringBuilder(field.length)
        var i = 0
        while (i < field.length) {
            val c = field[i]
            if (c == ESC && i + 1 < field.length) {
                out.append(
                    when (field[i + 1]) {
                        ESC_SEP -> SEP
                        ESC_NULL -> '\u0000'
                        else -> field[i + 1]
                    },
                )
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }
}
