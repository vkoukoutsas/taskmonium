package com.vkoukoutsas.taskmonium.core.data.mapping

import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import com.vkoukoutsas.taskmonium.core.database.model.AppDayUsageRow
import com.vkoukoutsas.taskmonium.core.database.model.DayTotalRow
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.DayTotal
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.SystemAppCategory
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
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

internal fun DayTotalRow.toDayTotal() = DayTotal(LocalDate.ofEpochDay(dayEpoch), foregroundMs, sessionCount)

internal fun AppEntity.toTrackedApp() = TrackedApp(
    packageName = packageName,
    label = label,
    categoryId = categoryId,
    isExcluded = userExcluded ?: excludedByDefault,
    systemCategory = systemCategory.toSystemCategory(),
    isInstalled = isInstalled,
)

internal fun CategoryEntity.toCategory() = Category(id, name, colorArgb, iconKey, sortOrder)
internal fun Category.toEntity() = CategoryEntity(id, name, colorArgb, iconKey, sortOrder)

/** Unknown/corrupt rows (unknown target or type) map to null and are skipped rather than crashing. */
internal fun UsageRuleEntity.toUsageRule(): UsageRule? {
    val target = toRuleTarget()
    val ruleType = RuleType.entries.firstOrNull { it.name == type }
    if (target == null || ruleType == null) return null
    return UsageRule(
        id = id,
        target = target,
        type = ruleType,
        minutesPerDay = minutesPerDay,
        activeDays = DayOfWeek.entries.filter { activeDaysMask and (1 shl it.ordinal) != 0 }.toSet(),
        enabled = enabled,
    )
}

private fun UsageRuleEntity.toRuleTarget(): RuleTarget? = when (targetType) {
    TARGET_APP -> targetValue?.let(RuleTarget::App)
    TARGET_CATEGORY -> targetValue?.toLongOrNull()?.let(RuleTarget::CategoryTarget)
    TARGET_TOTAL -> RuleTarget.TotalScreenTime
    else -> null
}

internal fun UsageRule.toEntity(): UsageRuleEntity {
    val (targetType, targetValue) = when (val t = target) {
        is RuleTarget.App -> TARGET_APP to t.packageName
        is RuleTarget.CategoryTarget -> TARGET_CATEGORY to t.categoryId.toString()
        RuleTarget.TotalScreenTime -> TARGET_TOTAL to null
    }
    return UsageRuleEntity(
        id = id,
        targetType = targetType,
        targetValue = targetValue,
        type = type.name,
        minutesPerDay = minutesPerDay,
        activeDaysMask = activeDays.fold(0) { mask, day -> mask or (1 shl day.ordinal) },
        enabled = enabled,
    )
}

private fun String?.toSystemCategory(): SystemAppCategory =
    SystemAppCategory.entries.firstOrNull { it.name == this } ?: SystemAppCategory.UNDEFINED

private const val TARGET_APP = "APP"
private const val TARGET_CATEGORY = "CATEGORY"
private const val TARGET_TOTAL = "TOTAL"
