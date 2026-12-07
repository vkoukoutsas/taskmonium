package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.NotificationLogRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TimeRange
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import java.time.Instant
import javax.inject.Inject
import kotlin.math.ceil

/**
 * GOAL-06b (docs/USAGE_TRACKING.md §6, A-GOAL-06b): run right after the goal check refreshed usage. When an app is
 * still in front, returns how long until it crosses the next limit threshold (80 % or 100 %) of a screen-time limit it
 * counts toward, so a one-time check can land then instead of up to 15 minutes later. Null: nothing to predict.
 */
class PredictLimitHitUseCase @Inject constructor(
    private val usageRepository: UsageRepository,
    private val appRepository: AppRepository,
    private val evaluateRules: EvaluateUsageRulesUseCase,
    private val evaluateRepeatGoals: EvaluateRepeatGoalsUseCase,
    private val notificationLog: NotificationLogRepository,
    private val timeSource: TimeSource,
) {
    suspend operator fun invoke(): Long? {
        val clock = ClockSnapshot(timeSource.nowMillis(), timeSource.zone())
        val front = frontApp(clock)
        val app = front?.let { appRepository.observeApp(it).first() }
        return if (front == null || app?.isExcluded == true) {
            null
        } else {
            predictFor(clock, front, app?.categoryId)
        }
    }

    private suspend fun predictFor(clock: ClockSnapshot, front: String, categoryId: Long?): Long? {
        val set = evaluateRules.ruleSets().first()
        val limits = set.rules.filter { rule ->
            rule.domain == TrackingDomain.SCREEN_TIME &&
                rule.type == RuleType.LIMIT &&
                rule.enabled &&
                !rule.isArchived &&
                !rule.partOnly &&
                LimitHitPredictor.counts(rule.target, front, categoryId, isExcluded = false)
        }
        if (limits.isEmpty()) return null
        val limitSet = RuleSet(limits, set.weekFields)
        val nonRepeat = if (limits.any { it.repeat == null }) {
            evaluateRules.forRuleSet(limitSet, clock)
        } else {
            flowOf(emptyList())
        }
        val repeat = if (limits.any { it.repeat != null }) {
            evaluateRepeatGoals.forRuleSet(limitSet, clock)
        } else {
            flowOf(emptyList())
        }
        val items = combine(nonRepeat, repeat) { a, b -> a + b }
            .first()
            .map { RuleProgressItem(it, RuleTargetInfo("")) }
        return LimitHitPredictor.delayMillis(
            items = items,
            front = front,
            category = categoryId,
            sent = notificationLog.sentKeys(),
            isExcluded = false,
        )
    }

    /** The app whose session the last refresh closed at "now": it is still open. */
    private suspend fun frontApp(clock: ClockSnapshot): String? {
        val from = clock.nowMillis - LOOK_BACK_MS
        val day = { ms: Long -> Instant.ofEpochMilli(ms).atZone(clock.zone).toLocalDate() }
        val range = TimeRange(from, clock.nowMillis, day(from), day(clock.nowMillis))
        val sessions = usageRepository.observeSessionsInRange(range).first()
        return LimitHitPredictor.frontApp(sessions, clock.nowMillis)
    }

    private companion object {
        const val LOOK_BACK_MS = 5 * 60_000L
    }
}

/** GOAL-06b: the pure part of [PredictLimitHitUseCase]. */
object LimitHitPredictor {
    /** A session ending this close to now was closed by the refresh, not by the user leaving the app. */
    const val STILL_OPEN_MS = 60_000L

    fun frontApp(sessions: List<UsageSession>, nowMillis: Long): String? =
        sessions.filter { it.endMillis >= nowMillis - STILL_OPEN_MS }.maxByOrNull { it.endMillis }?.packageName

    /**
     * The time until [front] (in [category], unless [isExcluded]) takes the first running screen-time limit it counts
     * toward over its next threshold not notified yet: 80 % while neither was sent, else 100 %. Null when no such
     * limit is running.
     */
    fun delayMillis(
        items: List<RuleProgressItem>,
        front: String,
        category: Long?,
        sent: Set<String>,
        isExcluded: Boolean = false,
    ): Long? = items.mapNotNull { delayFor(it, front, category, sent, isExcluded) }.minOrNull()

    @Suppress("CyclomaticComplexMethod") // one branch per prediction case
    private fun delayFor(
        item: RuleProgressItem,
        front: String,
        category: Long?,
        sent: Set<String>,
        isExcluded: Boolean,
    ): Long? {
        val progress = item.progress
        val rule = progress.rule
        val repeat = progress.repeat
        val current = repeat?.current
        val windowStart = current?.window?.first ?: progress.window?.first
        val unitStatus = current?.status ?: progress.status
        val repeatActive = repeat == null || (current != null && !repeat.isMet && repeat.isPossible)
        val running = rule.domain == TrackingDomain.SCREEN_TIME && rule.type == RuleType.LIMIT &&
            repeatActive && progress.status in RUNNING && unitStatus in RUNNING && windowStart != null
        if (!running || !counts(rule.target, front, category, isExcluded)) return null
        val used = current?.used ?: progress.used
        val targetAmount = current?.targetAmount ?: progress.targetAmount
        val overSent = "${rule.uid}|over|$windowStart" in sent
        val warnSent = "${rule.uid}|warn|$windowStart" in sent
        val warnAt = ceil(targetAmount * EvaluateUsageRulesUseCase.WARNING_FRACTION).toLong()
        val next = when {
            overSent -> null
            !warnSent && used < warnAt -> warnAt
            else -> targetAmount
        }
        return next?.let { it - used }?.takeIf { it > 0 }
    }

    internal fun counts(target: RuleTarget, front: String, category: Long?, isExcluded: Boolean): Boolean =
        !isExcluded && when (target) {
            is RuleTarget.App -> target.packageName == front
            is RuleTarget.CategoryTarget -> category != null && target.categoryId == category
            RuleTarget.TotalScreenTime -> true
            else -> false
        }

    private val RUNNING = setOf(RuleStatus.ON_TRACK, RuleStatus.WARNING)
}
