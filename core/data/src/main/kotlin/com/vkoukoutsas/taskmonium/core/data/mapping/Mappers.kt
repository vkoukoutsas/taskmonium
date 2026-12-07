@file:Suppress("TooManyFunctions") // every entity ↔ model mapping in one place

package com.vkoukoutsas.taskmonium.core.data.mapping

import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalEntryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RulePartEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import com.vkoukoutsas.taskmonium.core.database.model.AppDayUsageRow
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.GoalEntry
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.SystemAppCategory
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import java.time.DayOfWeek
import java.time.LocalDate

internal fun AppDayUsageRow.toAppUsage() = AppUsage(
    app = TrackedApp(
        packageName = packageName,
        label = label ?: packageName,
        categoryId = categoryId,
        isExcluded = isExcluded,
        systemCategory = systemCategory.toSystemCategory(),
        isInstalled = isInstalled ?: true,
    ),
    foregroundMillis = foregroundMs,
    sessionCount = sessionCount,
    lastUsedAtMillis = lastUsedMs,
)

internal fun AppEntity.toTrackedApp() = TrackedApp(
    packageName = packageName,
    label = label,
    categoryId = categoryId,
    isExcluded = userExcluded ?: excludedByDefault,
    systemCategory = systemCategory.toSystemCategory(),
    isInstalled = isInstalled,
    isExcludedByDefault = excludedByDefault,
    hasUserChoice = userExcluded != null,
)

internal fun CategoryEntity.toCategory() = Category(id, name, colorArgb, iconKey, sortOrder)
internal fun Category.toEntity() = CategoryEntity(id, name, colorArgb, iconKey, sortOrder)

/**
 * Unknown/corrupt rows (unknown target type or rule type) map to null and are skipped rather than crashing.
 * A CATEGORY row without a category (CAT-07 draft) maps to [RuleTarget.NoTarget], and is never enabled. A COMBINED row
 * gets [partUids] (CMB-01); with fewer than two parts (one was deleted) it is a draft and never enabled.
 */
internal fun UsageRuleEntity.toUsageRule(partUids: List<String> = emptyList()): UsageRule? {
    val target = if (targetType == TARGET_COMBINED) RuleTarget.Combined(partUids) else toRuleTarget()
    val ruleType = RuleType.entries.firstOrNull { it.name == type }
    val period = toRulePeriod()
    if (target == null || ruleType == null || period == null) return null
    return UsageRule(
        id = id,
        target = target,
        type = ruleType,
        amount = minutesPerDay,
        period = period,
        activeDays = DayOfWeek.entries.filter { activeDaysMask and (1 shl it.ordinal) != 0 }.toSet(),
        enabled = enabled && target != RuleTarget.NoTarget && (target as? RuleTarget.Combined)?.isValid(true) != false,
        uid = uid,
        targetLabel = targetLabel,
        reminderMinute = reminderMinute,
        archivedAt = archivedAt,
        partOnly = partOnly,
        createdAt = createdAtMs,
        repeat = toRepeat(),
    )
}

/** CMB-07: an unknown unit or a count below 1 (a newer app version's goal) means no repeat count. */
private fun UsageRuleEntity.toRepeat(): RuleRepeat? {
    val unit = RepeatUnit.entries.firstOrNull { it.name == repeatUnit } ?: return null
    return repeatCount?.takeIf { it > 0 }?.let { RuleRepeat(unit, it) }
}

/** CMB-01: rules with their parts; [parts] are all `rule_parts` rows, in order. */
internal fun List<UsageRuleEntity>.toUsageRules(parts: List<RulePartEntity>): List<UsageRule> {
    val partsByCombined = parts.groupBy({ it.combinedUid }, { it.partUid })
    return mapNotNull { it.toUsageRule(partsByCombined[it.uid].orEmpty()) }
}

private fun UsageRuleEntity.toRulePeriod(): RulePeriod? = when (periodType) {
    PERIOD_DAY -> RulePeriod.Daily

    PERIOD_WEEK -> RulePeriod.Weekly

    PERIOD_MONTH -> RulePeriod.Monthly

    PERIOD_YEAR -> RulePeriod.Yearly

    PERIOD_CUSTOM -> {
        val start = periodStart
        val end = periodEnd
        if (start != null &&
            end != null
        ) {
            RulePeriod.Custom(LocalDate.ofEpochDay(start), LocalDate.ofEpochDay(end))
        } else {
            null
        }
    }

    PERIOD_ONCE -> periodStart?.let { start ->
        RulePeriod.Once(LocalDate.ofEpochDay(start), periodEnd?.let(LocalDate::ofEpochDay))
    }

    else -> null
}

private fun UsageRuleEntity.toRuleTarget(): RuleTarget? = when (targetType) {
    TARGET_APP -> targetPackage?.let(RuleTarget::App) ?: RuleTarget.NoTarget
    TARGET_CATEGORY -> targetCategoryId?.let(RuleTarget::CategoryTarget) ?: RuleTarget.NoTarget
    TARGET_TOTAL -> RuleTarget.TotalScreenTime
    TARGET_FITNESS -> toFitnessTarget()
    TARGET_CUSTOM -> toCustomTarget()
    else -> null
}

/** CUS-02: an unknown kind (a newer app version's goal) is skipped, not guessed. */
private fun UsageRuleEntity.toCustomTarget(): RuleTarget.Custom? =
    CustomKind.entries.firstOrNull { it.name == customKind }?.let { kind ->
        RuleTarget.Custom(kind = kind, unit = customUnit, step = customStep, icon = icon)
    }

/** FIT-12: an unknown metric or activity group (a newer app version's rule) is skipped, not guessed. */
private fun UsageRuleEntity.toFitnessTarget(): RuleTarget.Fitness? {
    val ruleMetric = RuleMetric.entries.firstOrNull { it.name == metric && it.domain == TrackingDomain.FITNESS }
    val group = targetActivity?.let { name -> ActivityGroup.entries.firstOrNull { it.name == name } }
    val groupKnown = targetActivity == null || group != null
    return if (ruleMetric != null && groupKnown) RuleTarget.Fitness(ruleMetric, group) else null
}

/** [RuleTarget.NoTarget] is stored as a CATEGORY row without a category: the only way a draft loses its target. */
@Suppress("CyclomaticComplexMethod") // one column per target kind
internal fun UsageRule.toEntity(): UsageRuleEntity {
    val (targetType, pkg, categoryId) = when (val t = target) {
        is RuleTarget.App -> Triple(TARGET_APP, t.packageName, null)
        is RuleTarget.CategoryTarget -> Triple(TARGET_CATEGORY, null, t.categoryId)
        RuleTarget.TotalScreenTime -> Triple(TARGET_TOTAL, null, null)
        RuleTarget.NoTarget -> Triple(TARGET_CATEGORY, null, null)
        is RuleTarget.Fitness -> Triple(TARGET_FITNESS, null, null)
        is RuleTarget.Custom -> Triple(TARGET_CUSTOM, null, null)
        is RuleTarget.Combined -> Triple(TARGET_COMBINED, null, null)
    }
    val fitness = target as? RuleTarget.Fitness
    val custom = target as? RuleTarget.Custom
    return UsageRuleEntity(
        id = id,
        uid = uid,
        targetType = targetType,
        targetPackage = pkg,
        targetCategoryId = categoryId,
        targetLabel = targetLabel,
        type = type.name,
        minutesPerDay = amount,
        periodType = when (period) {
            RulePeriod.Daily -> PERIOD_DAY
            RulePeriod.Weekly -> PERIOD_WEEK
            RulePeriod.Monthly -> PERIOD_MONTH
            RulePeriod.Yearly -> PERIOD_YEAR
            is RulePeriod.Custom -> PERIOD_CUSTOM
            is RulePeriod.Once -> PERIOD_ONCE
        },
        periodStart = when (val p = period) {
            is RulePeriod.Custom -> p.start.toEpochDay()
            is RulePeriod.Once -> p.start.toEpochDay()
            else -> null
        },
        periodEnd = when (val p = period) {
            is RulePeriod.Custom -> p.end.toEpochDay()
            is RulePeriod.Once -> p.due?.toEpochDay()
            else -> null
        },
        activeDaysMask = activeDays.fold(0) { mask, day -> mask or (1 shl day.ordinal) },
        enabled = enabled,
        metric = target.metric.name,
        targetActivity = fitness?.group?.takeIf { fitness.metric != RuleMetric.STEPS }?.name,
        customKind = custom?.kind?.name,
        customUnit = custom?.unit?.trim()?.takeIf { it.isNotEmpty() },
        customStep = custom?.step ?: 1,
        icon = custom?.icon?.takeIf { it.isNotBlank() },
        reminderMinute = reminderMinute,
        archivedAt = archivedAt,
        partOnly = partOnly,
        createdAtMs = createdAt,
        repeatUnit = repeat?.unit?.name,
        repeatCount = repeat?.count,
    )
}

internal fun GoalEntryEntity.toGoalEntry() = GoalEntry(
    uid = uid,
    ruleUid = ruleUid,
    day = LocalDate.ofEpochDay(day),
    loggedAtMillis = loggedAtMs,
    amount = amount,
    note = note,
)

internal fun GoalEntry.toEntity() = GoalEntryEntity(
    uid = uid,
    ruleUid = ruleUid,
    day = day.toEpochDay(),
    loggedAtMs = loggedAtMillis,
    amount = amount,
    note = note,
)

private fun String?.toSystemCategory(): SystemAppCategory =
    SystemAppCategory.entries.firstOrNull { it.name == this } ?: SystemAppCategory.UNDEFINED

private const val TARGET_APP = "APP"
private const val TARGET_CATEGORY = "CATEGORY"
private const val TARGET_TOTAL = "TOTAL"
private const val TARGET_FITNESS = "FITNESS"
private const val TARGET_CUSTOM = "CUSTOM"
private const val TARGET_COMBINED = "COMBINED"
private const val PERIOD_ONCE = "ONCE"
private const val PERIOD_DAY = "DAY"
private const val PERIOD_WEEK = "WEEK"
private const val PERIOD_MONTH = "MONTH"
private const val PERIOD_YEAR = "YEAR"
private const val PERIOD_CUSTOM = "CUSTOM"
