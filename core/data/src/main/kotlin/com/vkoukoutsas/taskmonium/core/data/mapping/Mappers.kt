package com.vkoukoutsas.taskmonium.core.data.mapping

import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import com.vkoukoutsas.taskmonium.core.database.model.AppDayUsageRow
import com.vkoukoutsas.taskmonium.core.model.ActivityGroup
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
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
 * A CATEGORY row without a category (CAT-07 draft) maps to [RuleTarget.NoTarget], and is never enabled.
 */
internal fun UsageRuleEntity.toUsageRule(): UsageRule? {
    val target = toRuleTarget()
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
        enabled = enabled && target != RuleTarget.NoTarget,
        uid = uid,
        targetLabel = targetLabel,
    )
}

private fun UsageRuleEntity.toRulePeriod(): RulePeriod? = when (periodType) {
    PERIOD_DAY -> RulePeriod.Daily

    PERIOD_WEEK -> RulePeriod.Weekly

    PERIOD_MONTH -> RulePeriod.Monthly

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

    else -> null
}

private fun UsageRuleEntity.toRuleTarget(): RuleTarget? = when (targetType) {
    TARGET_APP -> targetPackage?.let(RuleTarget::App) ?: RuleTarget.NoTarget
    TARGET_CATEGORY -> targetCategoryId?.let(RuleTarget::CategoryTarget) ?: RuleTarget.NoTarget
    TARGET_TOTAL -> RuleTarget.TotalScreenTime
    TARGET_FITNESS -> toFitnessTarget()
    else -> null
}

/** FIT-12: an unknown metric or activity group (a newer app version's rule) is skipped, not guessed. */
private fun UsageRuleEntity.toFitnessTarget(): RuleTarget.Fitness? {
    val ruleMetric = RuleMetric.entries.firstOrNull { it.name == metric && it.domain == TrackingDomain.FITNESS }
    val group = targetActivity?.let { name -> ActivityGroup.entries.firstOrNull { it.name == name } }
    val groupKnown = targetActivity == null || group != null
    return if (ruleMetric != null && groupKnown) RuleTarget.Fitness(ruleMetric, group) else null
}

/** [RuleTarget.NoTarget] is stored as a CATEGORY row without a category: the only way a draft loses its target. */
internal fun UsageRule.toEntity(): UsageRuleEntity {
    val (targetType, pkg, categoryId) = when (val t = target) {
        is RuleTarget.App -> Triple(TARGET_APP, t.packageName, null)
        is RuleTarget.CategoryTarget -> Triple(TARGET_CATEGORY, null, t.categoryId)
        RuleTarget.TotalScreenTime -> Triple(TARGET_TOTAL, null, null)
        RuleTarget.NoTarget -> Triple(TARGET_CATEGORY, null, null)
        is RuleTarget.Fitness -> Triple(TARGET_FITNESS, null, null)
    }
    val fitness = target as? RuleTarget.Fitness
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
            is RulePeriod.Custom -> PERIOD_CUSTOM
        },
        periodStart = (period as? RulePeriod.Custom)?.start?.toEpochDay(),
        periodEnd = (period as? RulePeriod.Custom)?.end?.toEpochDay(),
        activeDaysMask = activeDays.fold(0) { mask, day -> mask or (1 shl day.ordinal) },
        enabled = enabled,
        metric = target.metric.name,
        targetActivity = fitness?.group?.takeIf { fitness.metric != RuleMetric.STEPS }?.name,
    )
}

private fun String?.toSystemCategory(): SystemAppCategory =
    SystemAppCategory.entries.firstOrNull { it.name == this } ?: SystemAppCategory.UNDEFINED

private const val TARGET_APP = "APP"
private const val TARGET_CATEGORY = "CATEGORY"
private const val TARGET_TOTAL = "TOTAL"
private const val TARGET_FITNESS = "FITNESS"
private const val PERIOD_DAY = "DAY"
private const val PERIOD_WEEK = "WEEK"
private const val PERIOD_MONTH = "MONTH"
private const val PERIOD_CUSTOM = "CUSTOM"
