package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.RuleResultRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.ResultSource
import com.vkoukoutsas.taskmonium.core.model.ResultStatus
import com.vkoukoutsas.taskmonium.core.model.ResultUnit
import com.vkoukoutsas.taskmonium.core.model.ResultsProgress
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleResult
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.WeekFields
import javax.inject.Inject
import javax.inject.Singleton

/**
 * GOAL-10 / GOAL-18 / GOAL-20: stores how each goal's windows ended, once they are final.
 *
 *  - A window is final at the end of the local day after its last day (C13): on day T, windows ending by T−2 are
 *    final. It also waits for the data: screen time copied and Health Connect synced past the window's end.
 *  - Each day D from the cursor on is evaluated as of the end of D by every area's own pipeline (screen time,
 *    fitness, personal and combined goals), so a stored result is what the tile showed at the end of the window.
 *    Every goal whose window ends on D gets a result; a daily goal on another weekday is [ResultStatus.INACTIVE].
 *  - The first run is the one-time backfill over all history with today's goal definitions ([ResultSource.BACKFILL],
 *    C12, GOAL-18). After it, daily runs only add new final windows ([ResultSource.FINAL]) and skip goals made after
 *    the window ended. A stored result is never rewritten, except by [recalculate] (GOAL-19).
 *  - Paused goals are stored as [ResultStatus.PAUSED]; archived goals and parts made inside a combined goal get none;
 *    an open-ended one-off goal has no window end, so it gets none either.
 * Runs one at a time; [progress] is set while a run covers more than a few days.
 */
@Singleton
class FinalizeRuleResultsUseCase @Inject constructor(
    private val evaluateRules: EvaluateUsageRulesUseCase,
    private val evaluateFitnessRules: EvaluateFitnessRulesUseCase,
    private val evaluateCustomGoals: EvaluateCustomGoalsUseCase,
    private val usageRepository: UsageRepository,
    private val fitnessRepository: FitnessRepository,
    private val results: RuleResultRepository,
    private val timeSource: TimeSource,
) {
    private val mutex = Mutex()
    private val progressFlow = MutableStateFlow<ResultsProgress?>(null)

    /** GOAL-18 / GOAL-19: the history calculation while it runs; null otherwise. */
    val progress: StateFlow<ResultsProgress?> = progressFlow.asStateFlow()

    /** Stores every window that became final since the last run. Returns how many days were worked through. */
    suspend operator fun invoke(): Int = mutex.withLock { run(recalc = false) }

    /** GOAL-19: works out the whole history again with today's definitions and replaces the stored results. */
    suspend fun recalculate(): Int = mutex.withLock {
        results.resetCursor()
        run(recalc = true)
    }

    private suspend fun run(recalc: Boolean): Int {
        val zone = timeSource.zone()
        val today = ClockSnapshot(timeSource.nowMillis(), zone).today
        val cursor = results.finalThroughDay.first()
        val set = evaluateRules.ruleSets().first()
        val last = lastFinalDay(today, set.rules, zone)
        val first = cursor?.plusDays(1) ?: (firstDataDay(zone) ?: last)
        if (first.isAfter(last)) return 0
        val source = when {
            recalc -> ResultSource.RECALC
            cursor == null -> ResultSource.BACKFILL
            else -> ResultSource.FINAL
        }
        val total = (last.toEpochDay() - first.toEpochDay() + 1).toInt()
        val showProgress = total > PROGRESS_AFTER_DAYS
        var day = first
        var done = 0
        val batch = mutableListOf<RuleResult>()
        try {
            while (!day.isAfter(last)) {
                batch += resultsFor(set, day, zone, source)
                done++
                if (done % BATCH_DAYS == 0 || day == last) {
                    results.store(batch.toList(), day, replace = recalc)
                    batch.clear()
                    if (showProgress) progressFlow.value = ResultsProgress(done, total, source)
                }
                day = day.plusDays(1)
            }
        } finally {
            progressFlow.value = null
        }
        return total
    }

    /** Every result for windows that end on [day], evaluated as of the end of [day]. */
    private suspend fun resultsFor(set: RuleSet, day: LocalDate, zone: ZoneId, source: ResultSource): List<RuleResult> {
        val ending = set.rules.filter { it.counts(day, zone, source) }
            .mapNotNull { rule -> endingWindow(rule, day, set.weekFields)?.let { rule.uid to it } }
            .toMap()
        if (ending.isEmpty()) return emptyList()
        val clock = ClockSnapshot(day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1, zone)
        val ruleSet = set
        val progress = combine(
            evaluateRules.forRuleSet(ruleSet, clock),
            evaluateFitnessRules.forRuleSet(ruleSet, clock),
            evaluateCustomGoals.forRuleSet(ruleSet, clock),
            EvaluateCombinedGoalsUseCase(evaluateRules, evaluateFitnessRules, evaluateCustomGoals)
                .forRuleSet(ruleSet, clock),
        ) { a, b, c, d -> a + b + c + d }.first().associateBy { it.rule.uid }
        val now = timeSource.nowMillis()
        return ending.mapNotNull { (uid, window) ->
            progress[uid]?.let { resultOf(it, window, source, now, definitionOf(it.rule, zone)) }
        }
    }

    /**
     * Archived goals and parts made inside a combined goal get no results. A FINAL result is only for goals that
     * existed when the window ended; the backfill and a recalculation take all.
     */
    private fun UsageRule.counts(day: LocalDate, zone: ZoneId, source: ResultSource): Boolean {
        val windowEnd = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val existed = source != ResultSource.FINAL || (createdAt ?: Long.MIN_VALUE) < windowEnd
        return !isArchived && !partOnly && existed
    }

    /** C13 plus the data: the last day whose windows are final now. */
    private suspend fun lastFinalDay(today: LocalDate, rules: List<UsageRule>, zone: ZoneId): LocalDate {
        var last = today.minusDays(FINAL_AFTER_DAYS)
        val domains = measuredDomains(rules)
        if (TrackingDomain.SCREEN_TIME in domains) {
            usageRepository.lastRefreshedAt.first()?.let { last = minOf(last, dayOf(it, zone).minusDays(1)) }
        }
        if (TrackingDomain.FITNESS in domains) {
            val status = fitnessRepository.status.first()
            // Connected but never synced: wait, rather than store "no data" for days Health Connect has.
            if (status.connected && status.enabled) {
                val synced = status.lastSyncAt ?: return today.minusYears(YEARS_BACK)
                last = minOf(last, dayOf(synced, zone).minusDays(1))
            }
        }
        return last
    }

    /** The areas whose data the stored results depend on; a combined goal depends on its parts' areas. */
    private fun measuredDomains(rules: List<UsageRule>): Set<TrackingDomain> {
        val byUid = rules.associateBy { it.uid }
        return rules.filter { it.enabled && !it.isArchived }.flatMap { rule ->
            (rule.target as? RuleTarget.Combined)?.partUids?.mapNotNull { byUid[it]?.domain } ?: listOf(rule.domain)
        }.toSet()
    }

    /** The first day with any screen time or fitness data: where the backfill starts. */
    private suspend fun firstDataDay(zone: ZoneId): LocalDate? = listOfNotNull(
        usageRepository.observeFirstDay().first(),
        fitnessRepository.observeFirstDataMillis().first()?.let { dayOf(it, zone) },
    ).minOrNull()

    companion object {
        /** C13: windows ending on day D are final from day D + 2. */
        const val FINAL_AFTER_DAYS = 2L

        /** Results and the cursor are written every this many days, so an interrupted backfill resumes. */
        private const val BATCH_DAYS = 31

        /** Shorter runs (the daily one) show no progress. */
        private const val PROGRESS_AFTER_DAYS = 7

        private const val QUOTE = '"'
        private const val BACKSLASH = '\\'

        /** Effectively "nothing final yet". */
        private const val YEARS_BACK = 100L

        private fun dayOf(millis: Long, zone: ZoneId): LocalDate =
            Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

        /**
         * The window of [rule] that ends on [day], or null. A one-off goal ends on its due day only; without one it
         * never ends.
         */
        fun endingWindow(rule: UsageRule, day: LocalDate, weekFields: WeekFields = WeekFields.ISO): DateWindow? =
            when (val period = rule.period) {
                is RulePeriod.Once -> period.due?.takeIf { it == day && !day.isBefore(period.start) }
                    ?.let { DateWindow(period.start, it) }

                else -> period.windowFor(day, weekFields)?.takeIf { it.last == day }
            }

        /** How a window ended, from the goal's progress as of the end of its last day. */
        fun statusOf(progress: RuleProgress): ResultStatus = when {
            progress.status == RuleStatus.PAUSED -> ResultStatus.PAUSED

            progress.status == RuleStatus.NOT_ACTIVE_TODAY -> ResultStatus.INACTIVE

            !progress.hasData -> ResultStatus.NO_DATA

            progress.rule.type == RuleType.MIN_GOAL ->
                if (progress.status == RuleStatus.REACHED) ResultStatus.MET else ResultStatus.NOT_MET

            progress.status == RuleStatus.EXCEEDED -> ResultStatus.OVER

            else -> ResultStatus.RESPECTED
        }

        fun resultOf(
            progress: RuleProgress,
            window: DateWindow,
            source: ResultSource,
            computedAtMs: Long,
            definition: String,
        ): RuleResult {
            val status = statusOf(progress)
            val measured = status != ResultStatus.NO_DATA && status != ResultStatus.PAUSED &&
                status != ResultStatus.INACTIVE
            return RuleResult(
                ruleUid = progress.rule.uid,
                unit = ResultUnit.PERIOD,
                window = window,
                status = status,
                amount = progress.used.takeIf { measured },
                target = progress.targetAmount,
                metByPartUid = progress.metPart?.let { met -> partUid(progress, met) },
                definition = definition,
                source = source,
                computedAtMs = computedAtMs,
            )
        }

        /** A measured part has a negative id; its uid is the original goal's (the copy keeps it). */
        private fun partUid(progress: RuleProgress, met: RuleProgress): String? = met.rule.uid.takeIf { uid ->
            (progress.rule.target as? RuleTarget.Combined)?.partUids?.contains(uid) == true
        }

        /**
         * GOAL-10: the goal's definition when the result was made, as compact JSON: what was measured and against
         * what, so a result stays readable after the goal is edited or deleted.
         */
        fun definitionOf(rule: UsageRule, zone: ZoneId): String {
            val fields = linkedMapOf<String, Any>(
                "type" to rule.type.name,
                "metric" to rule.metric.name,
                "amount" to rule.amount,
                "period" to periodName(rule.period),
            )
            when (val p = rule.period) {
                is RulePeriod.Custom -> fields += listOf("start" to p.start.toString(), "end" to p.end.toString())

                is RulePeriod.Once -> {
                    fields["start"] = p.start.toString()
                    p.due?.let { fields["end"] = it.toString() }
                }

                else -> Unit
            }
            if (rule.period == RulePeriod.Daily) fields["days"] = rule.activeDays.sorted().map { it.name }
            fields["target"] = targetKey(rule.target)
            (rule.target as? RuleTarget.Combined)?.let { fields["parts"] = it.partUids }
            fields["zone"] = zone.id
            return fields.entries.joinToString(",", "{", "}") { (key, value) -> quote(key) + ":" + jsonValue(value) }
        }

        private fun jsonValue(value: Any): String = when (value) {
            is Int -> value.toString()
            is List<*> -> value.joinToString(",", "[", "]") { quote(it.toString()) }
            else -> quote(value.toString())
        }

        private fun quote(text: String): String = buildString {
            append(QUOTE)
            text.forEach { c ->
                when {
                    c == QUOTE || c == BACKSLASH -> append(BACKSLASH).append(c)
                    c < ' ' -> append(BACKSLASH).append("u%04x".format(c.code))
                    else -> append(c)
                }
            }
            append(QUOTE)
        }
        private fun periodName(period: RulePeriod): String = when (period) {
            RulePeriod.Daily -> "DAY"
            RulePeriod.Weekly -> "WEEK"
            RulePeriod.Monthly -> "MONTH"
            is RulePeriod.Custom -> "CUSTOM"
            is RulePeriod.Once -> "ONCE"
        }

        private fun targetKey(target: RuleTarget): String = when (target) {
            is RuleTarget.App -> "app:${target.packageName}"
            is RuleTarget.CategoryTarget -> "category:${target.categoryId}"
            RuleTarget.TotalScreenTime -> "total"
            RuleTarget.NoTarget -> "none"
            is RuleTarget.Fitness -> "fitness:${target.metric.name}:${target.group?.name ?: "ANY"}"
            is RuleTarget.Custom -> "custom:${target.kind.name}:${target.unit.orEmpty()}"
            is RuleTarget.Combined -> "combined"
        }
    }
}
