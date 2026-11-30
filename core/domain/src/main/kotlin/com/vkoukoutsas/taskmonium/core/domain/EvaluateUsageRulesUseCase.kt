package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import javax.inject.Inject

/**
 * Goals & limits against one day's usage: the Goals tab (GOAL-01), App Detail (DET-05), Today (GOAL-04/05) and,
 * later, the limit notifications (GOAL-06).
 *
 * The day is the [clock]'s local day in the viewing zone, with the same clipped, non-hidden app totals as the usage
 * screen (RANGE-11), so a rule's "used" matches what Today shows. App, category and total rules are evaluated
 * independently: the same minutes count toward every rule that covers them (GOAL-09). Categories are the apps'
 * current ones.
 */
class EvaluateUsageRulesUseCase @Inject constructor(
    private val usageRepository: UsageRepository,
    private val ruleRepository: UsageRuleRepository,
) {
    operator fun invoke(clock: ClockSnapshot): Flow<List<RuleProgress>> {
        val day = UsagePeriod.Day(clock.today)
        return combine(
            ruleRepository.observeRules(),
            usageRepository.observeAppUsageInRange(day.range(clock.nowMillis, clock.zone)),
        ) { rules, apps -> evaluate(rules, apps, clock.today) }
    }

    companion object {
        /** Warn when this fraction of a limit is used. */
        const val WARNING_FRACTION = 0.8

        /** One result per rule, in the rules' order. Disabled rules come back as [RuleStatus.PAUSED]. */
        fun evaluate(rules: List<UsageRule>, apps: List<AppUsage>, date: LocalDate): List<RuleProgress> =
            rules.map { rule ->
                val used = usedMillis(rule.target, apps)
                RuleProgress(rule, used, status(rule, used, date))
            }

        fun usedMillis(target: RuleTarget, apps: List<AppUsage>): Long = when (target) {
            is RuleTarget.App -> apps.filter { it.app.packageName == target.packageName }.sumOf { it.foregroundMillis }

            is RuleTarget.CategoryTarget -> apps.filter { it.app.categoryId == target.categoryId }
                .sumOf { it.foregroundMillis }

            RuleTarget.TotalScreenTime -> apps.sumOf { it.foregroundMillis }

            RuleTarget.NoTarget -> 0
        }

        /** Thresholds are inclusive: exactly 80 % warns, exactly 100 % is exceeded or reached. */
        fun status(rule: UsageRule, used: Long, date: LocalDate): RuleStatus {
            val limit = rule.limitMillis
            return when {
                !rule.enabled -> RuleStatus.PAUSED

                date.dayOfWeek !in rule.activeDays -> RuleStatus.NOT_ACTIVE_TODAY

                rule.type == RuleType.MIN_GOAL -> if (used >= limit) RuleStatus.REACHED else RuleStatus.ON_TRACK

                // LIMIT and MAX_GOAL from here on
                used >= limit -> RuleStatus.EXCEEDED

                used >= limit * WARNING_FRACTION -> RuleStatus.WARNING

                else -> RuleStatus.ON_TRACK
            }
        }
    }
}
