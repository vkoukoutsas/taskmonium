package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsageRule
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
)

/** A rule's progress today with its target's name (GOAL-01, DET-05). */
data class RuleProgressItem(val progress: RuleProgress, val target: RuleTargetInfo) {
    val rule: UsageRule get() = progress.rule
}

/** Today's progress for every rule, with target names, for the Goals tab and App Detail. */
class ObserveRuleProgressUseCase @Inject constructor(
    private val evaluateRules: EvaluateUsageRulesUseCase,
    private val appRepository: AppRepository,
    private val categoryRepository: CategoryRepository,
) {
    operator fun invoke(clock: ClockSnapshot): Flow<List<RuleProgressItem>> = combine(
        evaluateRules(clock),
        appRepository.observeApps(),
        categoryRepository.observeCategories(),
    ) { progress, apps, categories ->
        val appsByPackage = apps.associateBy { it.packageName }
        val categoriesById = categories.associateBy { it.id }
        progress.map { RuleProgressItem(it, describe(it.rule, appsByPackage, categoriesById)) }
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

                RuleTarget.NoTarget -> RuleTargetInfo(
                    name = rule.targetLabel?.let { "$it (deleted)" } ?: "No target",
                    isMissing = true,
                )
            }

        const val TOTAL_NAME = "All screen time"
    }
}
