package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.customName
import com.vkoukoutsas.taskmonium.core.model.displayName
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

/** How a rule's target is shown: its name, and an app icon or a category color. */
data class RuleTargetInfo(
    val name: String,
    /** Set for app rules (icon). */
    val packageName: String? = null,
    /** Set for category rules (dot). */
    val categoryColorArgb: Long? = null,
    /** The app or category is gone: uninstalled app with a cached name, or a draft whose category was deleted. */
    val isMissing: Boolean = false,
    /** CUS-01: a custom goal's emoji (D9). */
    val icon: String? = null,
)

/** A rule's progress today with its target's name (GOAL-01, DET-05). */
data class RuleProgressItem(val progress: RuleProgress, val target: RuleTargetInfo) {
    val rule: UsageRule get() = progress.rule
    val domain: TrackingDomain get() = progress.rule.domain
}

/**
 * Today's progress for every rule of all areas (screen time, fitness FIT-12, custom goals CUS-04), with target names,
 * in creation order, for the Goals tab, App Detail and the notification check. Archived custom goals are left out.
 */
class ObserveRuleProgressUseCase @Inject constructor(
    private val evaluateRules: EvaluateUsageRulesUseCase,
    private val evaluateFitnessRules: EvaluateFitnessRulesUseCase,
    private val evaluateCustomGoals: EvaluateCustomGoalsUseCase,
    private val appRepository: AppRepository,
    private val categoryRepository: CategoryRepository,
) {
    operator fun invoke(clock: ClockSnapshot): Flow<List<RuleProgressItem>> = combine(
        evaluateRules(clock),
        evaluateFitnessRules(clock),
        evaluateCustomGoals(clock),
        appRepository.observeApps(),
        categoryRepository.observeCategories(),
    ) { screenTime, fitness, custom, apps, categories ->
        val appsByPackage = apps.associateBy { it.packageName }
        val categoriesById = categories.associateBy { it.id }
        (screenTime + fitness + custom)
            .sortedBy { it.rule.id }
            .map { RuleProgressItem(it, describe(it.rule, appsByPackage, categoriesById)) }
    }

    companion object {
        fun describe(rule: UsageRule, apps: Map<String, TrackedApp>, categories: Map<Long, Category>): RuleTargetInfo =
            when (val target = rule.target) {
                is RuleTarget.App -> {
                    val app = apps[target.packageName]
                    RuleTargetInfo(
                        name = app?.label ?: rule.targetLabel ?: target.packageName,
                        packageName = target.packageName,
                        isMissing = app?.isInstalled != true,
                    )
                }

                is RuleTarget.CategoryTarget -> categories[target.categoryId]?.let {
                    RuleTargetInfo(it.name, categoryColorArgb = it.colorArgb)
                } ?: RuleTargetInfo(rule.targetLabel ?: "Deleted category", isMissing = true)

                RuleTarget.TotalScreenTime -> RuleTargetInfo(TOTAL_NAME)

                is RuleTarget.Fitness -> RuleTargetInfo(target.displayName)

                is RuleTarget.Custom -> RuleTargetInfo(rule.customName, icon = target.icon)

                RuleTarget.NoTarget -> RuleTargetInfo(
                    name = rule.targetLabel?.let { "$it (deleted)" } ?: "No target",
                    isMissing = true,
                )
            }

        const val TOTAL_NAME = "All screen time"
    }
}
