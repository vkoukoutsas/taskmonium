package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.model.DailyUsage
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import javax.inject.Inject

/**
 * Goals & limits vs. the usage of one day. Used by the Goals screen (GOAL-04), the Today screen badges (GOAL-05)
 * and, later, the limit monitor that sends notifications (GOAL-06).
 */
class EvaluateUsageRulesUseCase @Inject constructor(
    private val usageRepository: UsageRepository,
    private val ruleRepository: UsageRuleRepository,
) {
    operator fun invoke(date: LocalDate): Flow<List<RuleProgress>> =
        combine(ruleRepository.observeRules(), usageRepository.observeDailyUsage(date)) { rules, usage ->
            evaluate(rules, usage)
        }

    companion object {
        /** Warn when this fraction of a limit is used. */
        const val WARNING_FRACTION = 0.8

        fun evaluate(rules: List<UsageRule>, usage: DailyUsage): List<RuleProgress> =
            rules.filter { it.enabled }.map { rule ->
                val used = usedMillis(rule.target, usage)
                RuleProgress(rule, used, status(rule, used, usage.date))
            }

        private fun usedMillis(target: RuleTarget, usage: DailyUsage): Long = when (target) {
            is RuleTarget.App -> usage.apps.filter {
                it.app.packageName == target.packageName
            }.sumOf { it.foregroundMillis }

            is RuleTarget.CategoryTarget -> usage.apps.filter {
                it.app.categoryId == target.categoryId
            }.sumOf { it.foregroundMillis }

            RuleTarget.TotalScreenTime -> usage.totalForegroundMillis
        }

        private fun status(rule: UsageRule, used: Long, date: LocalDate): RuleStatus {
            if (date.dayOfWeek !in rule.activeDays) return RuleStatus.NOT_ACTIVE_TODAY
            val limit = rule.minutesPerDay * 60_000L
            return when (rule.type) {
                RuleType.LIMIT, RuleType.MAX_GOAL -> when {
                    used >= limit -> RuleStatus.EXCEEDED
                    used >= limit * WARNING_FRACTION -> RuleStatus.WARNING
                    else -> RuleStatus.ON_TRACK
                }

                RuleType.MIN_GOAL -> if (used >= limit) RuleStatus.REACHED else RuleStatus.ON_TRACK
            }
        }
    }
}
