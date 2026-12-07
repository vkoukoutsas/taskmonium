package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.AchievementRepository
import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.GoalGroupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.RuleResultRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.model.Achievement
import com.vkoukoutsas.taskmonium.core.model.AchievementKind
import com.vkoukoutsas.taskmonium.core.model.AchievementScope
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.GoalGroup
import com.vkoukoutsas.taskmonium.core.model.Milestones
import com.vkoukoutsas.taskmonium.core.model.ResultStatus
import com.vkoukoutsas.taskmonium.core.model.ResultUnit
import com.vkoukoutsas.taskmonium.core.model.RuleResult
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.Streaks
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ACH-02 / ACH-03: earns achievements from the stored goal results (GOAL-10) only, so editing a goal or late data never
 * changes them. Everything is counted again from all results each time and only new ones are stored (A1: never taken
 * back). Runs after the goal history was worked out (backfill, daily run, recalculation).
 */
@Singleton
class EarnAchievementsUseCase @Inject constructor(
    private val results: RuleResultRepository,
    private val rules: UsageRuleRepository,
    private val apps: AppRepository,
    private val categories: CategoryRepository,
    private val groups: GoalGroupRepository,
    private val achievements: AchievementRepository,
    private val timeSource: TimeSource,
) {
    /** Stores what was newly earned and returns it. */
    suspend operator fun invoke(): List<Achievement> {
        val all = results.all()
        if (all.isEmpty()) return emptyList()
        return achievements.addNew(earned(all, context()), timeSource.nowMillis())
    }

    /** ACH-04: each goal's completions so far and its next milestone ("3 more for 10"). */
    suspend fun progress(): List<GoalMilestone> = milestones(results.all(), context().names)

    private suspend fun context(): Context {
        val ruleList = rules.observeRules().first()
        val appList = apps.observeApps().first()
        val appCategories = appList.associate { it.packageName to it.categoryId }
        val appsByPackage = appList.associateBy { it.packageName }
        val categoryNames = categories.observeCategories().first().associate { it.id to it.name }
        return Context(
            names = names(ruleList, appsByPackage, categoryNames),
            appCategories = appCategories,
            categoryNames = categoryNames,
            groups = groups.observeGroups().first(),
        )
    }

    /** ACH-04: a goal's completions and the milestone after them. */
    data class GoalMilestone(val ruleUid: String, val name: String, val completions: Int, val next: Int) {
        val left: Int get() = next - completions
    }

    /** What the counting needs besides the results: current goal names, apps' categories, groups. */
    data class Context(
        /** Goals that still exist, by uid; completions are earned for these only. */
        val names: Map<String, String>,
        val appCategories: Map<String, Long?> = emptyMap(),
        val categoryNames: Map<Long, String> = emptyMap(),
        val groups: List<GoalGroup> = emptyList(),
    )

    companion object {
        /** Every achievement [results] earn, whether stored already or not. */
        fun earned(results: List<RuleResult>, context: Context): List<Achievement> {
            val periods = results.filter { it.unit == ResultUnit.PERIOD }
            return completions(periods, context.names) + streaks(periods, context.names) +
                perfectPeriods(periods, context)
        }

        /** ACH-05 (A-STR-1): 3, 7, 14, 30 and 100 windows in a row, earned on the window that reached it. */
        fun streaks(results: List<RuleResult>, names: Map<String, String>): List<Achievement> =
            results.filter { it.ruleUid in names }.groupBy { it.ruleUid }.flatMap { (uid, own) ->
                Streaks.milestones(own).map { (threshold, result) ->
                    Achievement(
                        kind = AchievementKind.STREAK,
                        scope = AchievementScope.RULE,
                        threshold = threshold,
                        earnedDay = result.window.last,
                        source = result.source,
                        ruleUid = uid,
                        ruleName = names[uid],
                    )
                }
            }

        /** ACH-04: completions so far and the next milestone of every goal in [names], closest first. */
        fun milestones(results: List<RuleResult>, names: Map<String, String>): List<GoalMilestone> {
            val counts = results.filter { it.unit == ResultUnit.PERIOD && it.isSuccess }.groupingBy { it.ruleUid }
                .eachCount()
            return names.map { (uid, name) ->
                val count = counts[uid] ?: 0
                GoalMilestone(uid, name, count, Milestones.next(count))
            }.sortedWith(compareBy<GoalMilestone> { it.left }.thenBy { it.name })
        }

        /** ACH-02 (A2, A3): the n-th window reached (or limit kept) of each goal earns milestone n on its last day. */
        fun completions(results: List<RuleResult>, names: Map<String, String>): List<Achievement> =
            results.filter { it.ruleUid in names }.groupBy { it.ruleUid }.flatMap { (uid, own) ->
                val successes = own.filter { it.isSuccess }.sortedBy { it.window.last }
                Milestones.reached(successes.size).map { threshold ->
                    val result = successes[threshold - 1]
                    Achievement(
                        kind = AchievementKind.COMPLETIONS,
                        scope = AchievementScope.RULE,
                        threshold = threshold,
                        earnedDay = result.window.last,
                        source = result.source,
                        ruleUid = uid,
                        ruleName = names[uid],
                    )
                }
            }

        /**
         * ACH-03 (A5, A6): days, weeks and months on which every applicable goal of a scope was met, and the best run
         * of perfect days. Applicable: an "at least" goal (limits are left out, A6) that ran and was measured
         * (paused, not running that day and no data don't apply). A scope needs at least one applicable goal.
         */
        fun perfectPeriods(results: List<RuleResult>, context: Context): List<Achievement> {
            val facts = results.mapNotNull { result -> GoalFacts.of(result, context)?.let { result to it } }
            val scopes = scopesOf(facts.map { it.second }, context)
            return scopes.flatMap { scope ->
                val inScope = facts.filter { (_, fact) -> scope.covers(fact) }
                PeriodKind.entries.flatMap { kind ->
                    perfect(kind, inScope.filter { (_, fact) -> fact.period == kind }.map { it.first }, scope)
                }
            }
        }

        private fun perfect(kind: PeriodKind, results: List<RuleResult>, scope: ScopeRef): List<Achievement> {
            val windows = results.groupBy { it.window }.toSortedMap(
                compareBy<DateWindow> { it.last }.thenBy { it.first },
            )
            val perfectWindows = windows.filterValues { own -> own.all { it.status == ResultStatus.MET } }
            val earned = perfectWindows.entries.toList()
            val milestones = Milestones.reached(earned.size).map { threshold ->
                val (window, own) = earned[threshold - 1]
                scope.achievement(kind.achievement, threshold, window, own)
            }
            return if (kind == PeriodKind.DAY) milestones + runs(windows, scope) else milestones
        }

        /** Perfect days in a row; days without an applicable goal are skipped, a day not perfect ends the run. */
        private fun runs(days: Map<DateWindow, List<RuleResult>>, scope: ScopeRef): List<Achievement> {
            var run = 0
            var best = 0
            val earned = mutableListOf<Achievement>()
            days.forEach { (window, own) ->
                run = if (own.all { it.status == ResultStatus.MET }) run + 1 else 0
                if (run > best) {
                    best = run
                    if (run in Milestones.RUNS) {
                        earned += scope.achievement(AchievementKind.PERFECT_RUN, run, window, own)
                    }
                }
            }
            return earned
        }

        private fun scopesOf(facts: List<GoalFacts>, context: Context): List<ScopeRef> = buildList {
            add(ScopeRef(AchievementScope.TOTAL))
            facts.map { it.area }.distinct().sorted().forEach { add(ScopeRef(it)) }
            facts.mapNotNull { it.categoryId }.distinct().sorted().forEach { id ->
                add(ScopeRef(AchievementScope.CATEGORY, id.toString(), context.categoryNames[id]))
            }
            context.groups.forEach { add(ScopeRef(AchievementScope.GROUP, it.uid, it.name, it.ruleUids)) }
        }

        /** The names goals are shown with; a combined goal without a name is called after its parts. */
        fun names(rules: List<UsageRule>, apps: Set<String>, categoryNames: Map<Long, String>): Map<String, String> =
            names(rules, apps.associateWith { TrackedApp(it, it) }, categoryNames)

        /** The names goals are shown with; a combined goal without a name is called after its parts. */
        fun names(
            rules: List<UsageRule>,
            apps: Map<String, TrackedApp>,
            categoryNames: Map<Long, String>,
        ): Map<String, String> {
            val byUid = rules.associateBy { it.uid }
            fun nameOf(rule: UsageRule): String = when (val target = rule.target) {
                is RuleTarget.Combined -> rule.targetLabel?.trim()?.takeIf { it.isNotEmpty() }
                    ?: target.partUids.mapNotNull { byUid[it] }
                        .joinToString(" or ") { plainName(it, apps, categoryNames) }
                        .ifEmpty { "Combined goal" }

                else -> plainName(rule, apps, categoryNames)
            }
            return rules.filterNot { it.partOnly || it.isArchived }.associate { it.uid to nameOf(it) }
        }

        private fun plainName(
            rule: UsageRule,
            apps: Map<String, TrackedApp>,
            categoryNames: Map<Long, String>,
        ): String = when (val target = rule.target) {
            is RuleTarget.App -> apps[target.packageName]?.label?.takeIf { it != target.packageName }
                ?: rule.targetLabel
                ?: apps[target.packageName]?.label
                ?: target.packageName

            is RuleTarget.CategoryTarget -> categoryNames[target.categoryId] ?: rule.targetLabel ?: "Category"

            // App and category targets are named above; the others need no category lookup.
            else -> ObserveRuleProgressUseCase.describe(rule, apps, emptyMap()).name
        }
    }

    /** ACH-03: which stored period kinds count as a perfect day, week or month. */
    private enum class PeriodKind(val periodName: String, val achievement: AchievementKind) {
        DAY("DAY", AchievementKind.PERFECT_DAYS),
        WEEK("WEEK", AchievementKind.PERFECT_WEEKS),
        MONTH("MONTH", AchievementKind.PERFECT_MONTHS),
    }

    /** A scope with its reference: an area, a category, a group or everything. */
    private data class ScopeRef(
        val scope: AchievementScope,
        val ref: String? = null,
        val name: String? = null,
        val members: Set<String> = emptySet(),
    ) {
        fun covers(fact: GoalFacts): Boolean = when (scope) {
            AchievementScope.TOTAL -> true
            AchievementScope.CATEGORY -> fact.categoryId?.toString() == ref
            AchievementScope.GROUP -> fact.ruleUid in members
            else -> fact.area == scope
        }

        fun achievement(kind: AchievementKind, threshold: Int, window: DateWindow, own: List<RuleResult>) = Achievement(
            kind = kind,
            scope = scope,
            threshold = threshold,
            earnedDay = window.last,
            source = own.first().source,
            scopeRef = ref,
            scopeName = name,
        )
    }

    /**
     * What a result says about its goal, from the definition stored with it (so a deleted or edited goal still
     * counts as it was): its area and screen-time category. Null when it doesn't apply to perfect periods.
     */
    private data class GoalFacts(
        val ruleUid: String,
        val area: AchievementScope,
        val categoryId: Long?,
        val period: PeriodKind?,
    ) {
        companion object {
            private val TYPE = Regex(""""type":"(\w+)"""")
            private val METRIC = Regex(""""metric":"(\w+)"""")
            private val PERIOD = Regex(""""period":"(\w+)"""")
            private val TARGET = Regex(""""target":"([^"]*)"""")

            fun of(result: RuleResult, context: Context): GoalFacts? {
                val applies = result.status == ResultStatus.MET || result.status == ResultStatus.NOT_MET
                val type = TYPE.find(result.definition)?.groupValues?.get(1)
                val area = areaOf(METRIC.find(result.definition)?.groupValues?.get(1))
                if (!applies || type != MIN_GOAL || area == null) return null
                val periodName = PERIOD.find(result.definition)?.groupValues?.get(1)
                val period = PeriodKind.entries.firstOrNull { it.periodName == periodName }
                val target = TARGET.find(result.definition)?.groupValues?.get(1).orEmpty()
                val category = when {
                    target.startsWith(CATEGORY_KEY) -> target.removePrefix(CATEGORY_KEY).toLongOrNull()
                    target.startsWith(APP_KEY) -> context.appCategories[target.removePrefix(APP_KEY)]
                    else -> null
                }
                return GoalFacts(result.ruleUid, area, category, period)
            }

            private fun areaOf(metric: String?): AchievementScope? = when (metric) {
                "SCREEN_TIME" -> AchievementScope.SCREEN_TIME
                "STEPS", "ACTIVITY_MINUTES", "ACTIVITY_SESSIONS" -> AchievementScope.FITNESS
                "CUSTOM_COUNT" -> AchievementScope.PERSONAL
                "COMBINED" -> AchievementScope.COMBINED
                else -> null
            }

            private const val MIN_GOAL = "MIN_GOAL"
            private const val CATEGORY_KEY = "category:"
            private const val APP_KEY = "app:"
        }
    }
}
