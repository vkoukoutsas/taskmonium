package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.GoalEntryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.RuleResultRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.ResultSource
import com.vkoukoutsas.taskmonium.core.model.ResultStatus
import com.vkoukoutsas.taskmonium.core.model.ResultUnit
import com.vkoukoutsas.taskmonium.core.model.ResultsProgress
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleResult
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.isSuccess
import com.vkoukoutsas.taskmonium.core.model.unitCopy
import com.vkoukoutsas.taskmonium.core.model.unitsOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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
 *    the window ended. A stored result is never rewritten, except by [recalculate] (GOAL-19), which replaces the
 *    results and drops windows that no longer exist; a recalculation stopped half-way is resumed as one (REV-05).
 *  - Paused goals are stored as [ResultStatus.PAUSED]; archived goals and parts made inside a combined goal get none;
 *    an open-ended one-off goal has no window end, so it gets none either.
 * Runs one at a time; [progress] is set while a run covers more than a few days.
 */
@Singleton
@Suppress("LongParameterList", "TooManyFunctions") // every pipeline the results depend on; one helper per window
class FinalizeRuleResultsUseCase @Inject constructor(
    private val evaluateRules: EvaluateUsageRulesUseCase,
    private val evaluateFitnessRules: EvaluateFitnessRulesUseCase,
    private val evaluateCustomGoals: EvaluateCustomGoalsUseCase,
    private val usageRepository: UsageRepository,
    private val fitnessRepository: FitnessRepository,
    private val results: RuleResultRepository,
    private val timeSource: TimeSource,
    /** ACH-02 / ACH-03: earned from the results after each run that stored any; null in tests that don't need it. */
    private val earnAchievements: EarnAchievementsUseCase? = null,
    /** REV-05: personal-goal entries, where a backfill of personal goals starts; null in tests that don't need it. */
    private val goalEntries: GoalEntryRepository? = null,
) {
    private val mutex = Mutex()
    private val progressFlow = MutableStateFlow<ResultsProgress?>(null)

    /** GOAL-18 / GOAL-19: the history calculation while it runs; null otherwise. */
    val progress: StateFlow<ResultsProgress?> = progressFlow.asStateFlow()

    /**
     * Stores every window that became final since the last run. Returns how many days were worked through. REV-05: a
     * recalculation that was stopped half-way is finished first, still replacing results.
     */
    suspend operator fun invoke(): Int = mutex.withLock { run().also { earn(it) } }

    /** GOAL-19: works out the whole history again with today's definitions and replaces the stored results. */
    suspend fun recalculate(): Int = mutex.withLock {
        results.startRecalculation()
        run().also { earn(it) }
    }

    /** A1: a recalculation can add achievements, never remove them. */
    private suspend fun earn(days: Int) {
        if (days > 0) earnAchievements?.invoke()
    }

    @Suppress("CyclomaticComplexMethod") // one branch per rule kind
    private suspend fun run(): Int {
        val zone = timeSource.zone()
        val today = ClockSnapshot(timeSource.nowMillis(), zone).today
        val cursor = results.finalThroughDay.first()
        val recalc = results.recalculating.first()
        val set = evaluateRules.ruleSets().first()
        val last = lastFinalDay(today, set.rules, zone)
        val first = cursor?.plusDays(1) ?: (firstDataDay(set.rules, today, zone) ?: last)
        if (first.isAfter(last)) {
            // A recalculation stopped after storing its last day: nothing is left to replace.
            if (recalc && cursor != null) results.finishRecalculation()
            return 0
        }
        val source = when {
            recalc -> ResultSource.RECALC
            cursor == null -> ResultSource.BACKFILL
            else -> ResultSource.FINAL
        }
        // REV-05: a recalculation replaces these goals' results day range by day range, stale windows included.
        val recalculated = set.rules.filter { !it.isArchived && !it.partOnly }.map { it.uid }.toSet().takeIf { recalc }
        val total = (last.toEpochDay() - first.toEpochDay() + 1).toInt()
        val showProgress = total > PROGRESS_AFTER_DAYS
        var day = first
        var batchFrom = first
        var done = 0
        val batch = mutableListOf<RuleResult>()
        try {
            while (!day.isAfter(last)) {
                batch += resultsFor(set, day, zone, source, batch)
                done++
                if (done % BATCH_DAYS == 0 || day == last) {
                    storeBatch(batch.toList(), batchFrom, day, last, recalculated)
                    batch.clear()
                    batchFrom = day.plusDays(1)
                    if (showProgress) progressFlow.value = ResultsProgress(done, total, source)
                }
                day = day.plusDays(1)
            }
            if (recalc) results.finishRecalculation()
        } finally {
            progressFlow.value = null
        }
        return total
    }

    /**
     * Stores the results of the days `[from, day]`. REV-05: in a recalculation ([recalculated] = its goals) they
     * replace those goals' results ending in these days, stale windows included; the last batch also clears what an
     * older run made final after [last].
     */
    private suspend fun storeBatch(
        batch: List<RuleResult>,
        from: LocalDate,
        day: LocalDate,
        last: LocalDate,
        recalculated: Set<String>?,
    ) {
        if (recalculated == null) {
            results.store(batch, day)
        } else {
            results.storeRecalculated(batch, recalculated, from, day, if (day == last) LocalDate.MAX else day)
        }
    }

    /**
     * Every result for windows that end on [day], evaluated as of the end of [day]. CMB-07: a repeat-count goal is
     * evaluated as its daily or weekly copy ([unitCopy]) and gets a DAY or WEEK result for each day or week, plus a
     * PERIOD result counting them when its own period ends; [pending] are this run's results not stored yet.
     */
    private suspend fun resultsFor(
        set: RuleSet,
        day: LocalDate,
        zone: ZoneId,
        source: ResultSource,
        pending: List<RuleResult>,
    ): List<RuleResult> {
        val counted = set.rules.filter { it.counts(day, zone, source) }
        val ending = counted
            .mapNotNull { rule -> endingWindow(rule.unitCopy(), day, set.weekFields)?.let { rule.uid to it } }
            .toMap()
        val periodEnds = counted.any { it.repeat != null && endingWindow(it, day, set.weekFields) != null }
        if (ending.isEmpty() && !periodEnds) return emptyList()
        val now = timeSource.nowMillis()
        val own = if (ending.isEmpty()) {
            emptyList()
        } else {
            val clock = endOfDayClock(day, zone)
            val byUid = counted.associateBy { it.uid }
            val endingRules = ending.keys.map { uid ->
                val rule = byUid.getValue(uid)
                if (rule.repeat != null) rule.unitCopy() else rule
            }
            val combinedRules = endingRules.filter { it.target is RuleTarget.Combined }
            val progress = evaluateEnding(endingRules, combinedRules, set.rules, set.weekFields, clock)
            ending.mapNotNull { (uid, window) ->
                val rule = byUid.getValue(uid)
                progress[uid]?.let { resultOf(it.copy(rule = rule), window, source, now, definitionOf(rule, zone)) }
            }
        }
        val periods = counted.filter { it.repeat != null }.mapNotNull { rule ->
            endingWindow(rule, day, set.weekFields)?.let { window ->
                val unit = unitOf(rule)
                val units = (results.observe(rule.uid, unit, window.withWeekBefore()).first() + pending + own)
                    .filter { it.ruleUid == rule.uid && it.unit == unit }
                    .associateBy { it.window }
                repeatResultOf(rule, window, units, set.weekFields, source, now, definitionOf(rule, zone))
            }
        }
        return own + periods
    }

    private suspend fun evaluateEnding(
        endingRules: List<UsageRule>,
        combinedRules: List<UsageRule>,
        allRules: List<UsageRule>,
        weekFields: WeekFields,
        clock: ClockSnapshot,
    ): Map<String, RuleProgress> {
        val directSet = RuleSet(endingRules, weekFields)
        val combinedFlow = if (combinedRules.isEmpty()) {
            flowOf(emptyList())
        } else {
            val partUids = combinedRules.flatMap { (it.target as RuleTarget.Combined).partUids }.toSet()
            val parts = allRules.filter { it.uid in partUids }
            val combinedSet = RuleSet((combinedRules + parts).distinctBy { it.uid }, weekFields)
            EvaluateCombinedGoalsUseCase(evaluateRules, evaluateFitnessRules, evaluateCustomGoals)
                .forRuleSet(combinedSet, clock)
        }
        return combine(
            evaluateRules.forRuleSet(directSet, clock),
            evaluateFitnessRules.forRuleSet(directSet, clock),
            evaluateCustomGoals.forRuleSet(directSet, clock),
            combinedFlow,
        ) { a, b, c, d -> a + b + c + d }.first().associateBy { it.rule.uid }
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
    @Suppress("ReturnCount") // early exits keep the day scan flat
    private suspend fun lastFinalDay(today: LocalDate, rules: List<UsageRule>, zone: ZoneId): LocalDate {
        var last = today.minusDays(FINAL_AFTER_DAYS)
        val domains = measuredDomains(rules)
        if (TrackingDomain.SCREEN_TIME in domains) {
            // REV-05: never copied (first start, or just restored): wait, rather than store "nothing used".
            val refreshed = usageRepository.lastRefreshedAt.first() ?: return today.minusYears(YEARS_BACK)
            last = minOf(last, dayOf(refreshed, zone).minusDays(1))
        }
        if (TrackingDomain.FITNESS in domains) {
            // REV-05: a worker's process hasn't read the connection yet (it starts as "no permissions"); read it now,
            // so a connected phone is never taken for a disconnected one.
            fitnessRepository.refreshConnection()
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

    /** The first day with any screen time, fitness data or personal-goal entry: where the backfill starts. */
    private suspend fun firstDataDay(rules: List<UsageRule>, today: LocalDate, zone: ZoneId): LocalDate? =
        listOfNotNull(
            usageRepository.observeFirstDay().first(),
            fitnessRepository.observeFirstDataMillis().first()?.let { dayOf(it, zone) },
            firstEntryDay(rules, today),
        ).minOrNull()

    /** REV-05: the first day anything was logged for a personal goal, so a user with only those gets all of it. */
    private suspend fun firstEntryDay(rules: List<UsageRule>, today: LocalDate): LocalDate? {
        val entries = goalEntries ?: return null
        val everything = DateWindow(LocalDate.ofEpochDay(0), today)
        return rules.filter { it.target is RuleTarget.Custom }
            .mapNotNull { rule -> entries.observeEntries(rule.uid, everything).first().minOfOrNull { it.day } }
            .minOrNull()
    }

    @Suppress("TooManyFunctions") // the pure parts of finalizing, tested directly
    companion object {
        /** C13: windows ending on day D are final from day D + 2. */
        const val FINAL_AFTER_DAYS = 2L
        private const val PROVISIONAL_LOOKBACK_DAYS = 366L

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

        /**
         * GOAL-20: how many windows of [rule] ended after [lastStored] and before [today]: ended, but not final yet
         * (stored from [FINAL_AFTER_DAYS] days after their end, once the data is copied). Looks back at most a year.
         */
        fun provisionalWindows(rule: UsageRule, lastStored: LocalDate?, today: LocalDate, weekFields: WeekFields): Int {
            val from = maxOf(lastStored?.plusDays(1) ?: return 0, today.minusDays(PROVISIONAL_LOOKBACK_DAYS))
            return generateSequence(from) { it.plusDays(1) }
                .takeWhile { it.isBefore(today) }
                .count { endingWindow(rule, it, weekFields) != null }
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

        /**
         * How a window ended. CMB-07: for a repeat-count goal [progress] is one day's or week's (the rule may be the
         * repeat goal itself), stored as a DAY or WEEK result.
         */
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
                unit = if (progress.rule.repeat != null) unitOf(progress.rule) else ResultUnit.PERIOD,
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

        /** CMB-07: what a repeat-count goal's day or week results are stored as. */
        fun unitOf(rule: UsageRule): ResultUnit =
            if (rule.repeat?.unit == RepeatUnit.WEEK) ResultUnit.WEEK else ResultUnit.DAY

        /**
         * CMB-07: a repeat-count goal's period from its days' or weeks' results ([units] by window): met (or kept)
         * when at least the count of them succeeded; paused when its last one was; no data when none was measured.
         * The amount is how many succeeded, the target the count.
         */
        @Suppress("LongParameterList") // the same inputs as [resultOf], plus the units
        fun repeatResultOf(
            rule: UsageRule,
            window: DateWindow,
            units: Map<DateWindow, RuleResult>,
            weekFields: WeekFields,
            source: ResultSource,
            computedAtMs: Long,
            definition: String,
        ): RuleResult {
            val repeat = requireNotNull(rule.repeat)
            val own = repeat.unitsOf(window, rule.activeDays, weekFields).mapNotNull { units[it] }
            val done = own.count { RuleRepeat.isSuccess(rule.type, it.status) }
            val measured = own.any { it.amount != null }
            val min = rule.type == RuleType.MIN_GOAL
            val status = when {
                own.lastOrNull()?.status == ResultStatus.PAUSED -> ResultStatus.PAUSED
                !measured -> ResultStatus.NO_DATA
                done >= repeat.count -> if (min) ResultStatus.MET else ResultStatus.RESPECTED
                else -> if (min) ResultStatus.NOT_MET else ResultStatus.OVER
            }
            return RuleResult(
                ruleUid = rule.uid,
                unit = ResultUnit.PERIOD,
                window = window,
                status = status,
                amount = done.toLong().takeIf { status != ResultStatus.PAUSED && measured },
                target = repeat.count.toLong(),
                metByPartUid = null,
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
            rule.repeat?.let {
                fields["repeat"] = it.unit.name
                fields["count"] = it.count
            }
            if (rule.period == RulePeriod.Daily || rule.repeat != null) {
                fields["days"] = rule.activeDays.sorted().map { it.name }
            }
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
            RulePeriod.Yearly -> "YEAR"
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
