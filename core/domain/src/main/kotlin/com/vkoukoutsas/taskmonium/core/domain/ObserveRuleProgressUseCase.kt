package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.RuleResultRepository
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.customName
import com.vkoukoutsas.taskmonium.core.model.displayName
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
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

/**
 * A rule's progress today with its target's name (GOAL-01, DET-05). CMB-04: a combined goal's [parts] are its parts
 * measured over its window; their rules have negative ids and are not stored rules.
 */
data class RuleProgressItem(
    val progress: RuleProgress,
    val target: RuleTargetInfo,
    val parts: List<RuleProgressItem> = emptyList(),
) {
    val rule: UsageRule get() = progress.rule
    val domain: TrackingDomain get() = progress.rule.domain

    /** CMB-04: the part that met the combined goal. */
    val metPart: RuleProgressItem? get() = parts.firstOrNull { it.progress.status == RuleStatus.REACHED }

    /** CMB-04: the measured part closest to done (what the tile and ring show). */
    val closestPart: RuleProgressItem? get() = parts.firstOrNull { it.progress == progress.closestPart }
}

/**
 * Today's progress for every rule of all areas (screen time, fitness FIT-12, custom goals CUS-04, combined goals
 * CMB-04, repeat-count goals CMB-07), with target names, in creation order, for the Goals tab, App Detail and the
 * notification check. Archived custom goals and parts made inside a combined goal (CMB-01) are left out.
 */
class ObserveRuleProgressUseCase @Inject constructor(
    private val evaluateRules: EvaluateUsageRulesUseCase,
    private val evaluateFitnessRules: EvaluateFitnessRulesUseCase,
    private val evaluateCustomGoals: EvaluateCustomGoalsUseCase,
    private val appRepository: AppRepository,
    private val categoryRepository: CategoryRepository,
    private val ruleResults: RuleResultRepository,
) {
    /** The rules and the week setting are observed once and shared by the areas (ARCH-02). */
    @OptIn(ExperimentalCoroutinesApi::class)
    operator fun invoke(clock: ClockSnapshot): Flow<List<RuleProgressItem>> = combine(
        evaluateRules.ruleSets().flatMapLatest { set ->
            combine(
                evaluateRules.forRuleSet(set, clock),
                evaluateFitnessRules.forRuleSet(set, clock),
                evaluateCustomGoals.forRuleSet(set, clock),
                EvaluateCombinedGoalsUseCase(evaluateRules, evaluateFitnessRules, evaluateCustomGoals)
                    .forRuleSet(set, clock),
                EvaluateRepeatGoalsUseCase(evaluateRules, evaluateFitnessRules, evaluateCustomGoals, ruleResults)
                    .forRuleSet(set, clock),
            ) { screenTime, fitness, custom, combined, repeat -> screenTime + fitness + custom + combined + repeat }
        },
        appRepository.observeApps(),
        categoryRepository.observeCategories(),
    ) { progress, apps, categories ->
        val appsByPackage = apps.associateBy { it.packageName }
        val categoriesById = categories.associateBy { it.id }
        progress
            .filterNot { it.rule.partOnly }
            .sortedBy { it.rule.id }
            .map { item(it, appsByPackage, categoriesById) }
    }

    companion object {
        /** An item with its target's name; a combined goal's parts get theirs too, and name it if it has no name. */
        fun item(progress: RuleProgress, apps: Map<String, TrackedApp>, categories: Map<Long, Category>) =
            if (progress.rule.target is RuleTarget.Combined) {
                // CMB-07: a repeat-count combined goal shows its current day's or week's parts.
                val parts = (progress.repeat?.current ?: progress).parts
                    .map { RuleProgressItem(it, describe(it.rule, apps, categories)) }
                val name = progress.rule.targetLabel?.trim()?.takeIf { it.isNotEmpty() }
                    ?: parts.joinToString(" or ") { it.target.name }.ifEmpty { "Combined goal" }
                val missing = parts.size < RuleTarget.Combined.MIN_PARTS
                RuleProgressItem(progress, RuleTargetInfo(name, isMissing = missing), parts)
            } else {
                RuleProgressItem(progress, describe(progress.rule, apps, categories))
            }

        @Suppress("CyclomaticComplexMethod") // one name per kind of target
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

                is RuleTarget.Combined -> RuleTargetInfo(rule.targetLabel ?: "Combined goal")

                RuleTarget.NoTarget -> RuleTargetInfo(
                    name = rule.targetLabel?.let { "$it (deleted)" } ?: "No target",
                    isMissing = true,
                )
            }

        const val TOTAL_NAME = "All screen time"
    }
}
