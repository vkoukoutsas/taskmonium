package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.GoalEntryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.GoalEntry
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.quickAmount
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject

/** What a quick log did: added an entry, or (unchecking a done goal) removed one. Either can be undone. */
sealed interface QuickLogResult {
    val entry: GoalEntry

    data class Added(override val entry: GoalEntry) : QuickLogResult

    data class Removed(override val entry: GoalEntry) : QuickLogResult
}

/**
 * CUS-04: the one write path for custom goals, used by the Goals tab, the log sheet and the notification action
 * (CUS-09). Entries are for today unless a past day is given; never for a future day.
 */
@Suppress("ReturnCount") // early returns for a rule that is gone or not a custom goal
class LogCustomGoalUseCase @Inject constructor(
    private val entryRepository: GoalEntryRepository,
    private val ruleRepository: UsageRuleRepository,
    private val userDataRepository: UserDataRepository,
    private val timeSource: TimeSource,
) {
    /**
     * The quick button (D2): a done / not-done goal that is already done in its window (a repeat-count goal: its
     * current day or week) is unchecked (its newest entry removed); otherwise one step is added for today. Null when
     * the rule is not a custom goal, or when it is done and [uncheck] is false (the notification action, CUS-09: a
     * second tap must not undo the first).
     */
    suspend fun quickLog(ruleId: Long, uncheck: Boolean = true): QuickLogResult? {
        val rule = customRule(ruleId) ?: return null
        val target = rule.target as RuleTarget.Custom
        val window = window(rule)
        if (target.kind == CustomKind.CHECK && window != null) {
            val done = (entryRepository.observeTotals(window).first()[rule.uid]?.total ?: 0) >= rule.targetAmount
            if (done && !uncheck) return null
            if (done) return entryRepository.removeLatest(rule.uid, window)?.let(QuickLogResult::Removed)
        }
        return QuickLogResult.Added(add(rule, target.quickAmount, today()))
    }

    /** Adds [amount] (> 0) for [day] (today by default, never later). */
    suspend fun log(ruleId: Long, amount: Int, day: LocalDate? = null): GoalEntry? {
        val rule = customRule(ruleId) ?: return null
        return add(rule, amount, day ?: today())
    }

    /** "−": removes the newest entry of the goal's current window (a repeat-count goal: its current day or week). */
    suspend fun removeLatest(ruleId: Long): GoalEntry? {
        val rule = customRule(ruleId) ?: return null
        val window = window(rule) ?: return null
        return entryRepository.removeLatest(rule.uid, window)
    }

    /** "Set amount": [day]'s entries become [total]. */
    suspend fun setDayTotal(ruleId: Long, total: Int, day: LocalDate? = null) {
        val rule = customRule(ruleId) ?: return
        val date = day ?: today()
        require(!date.isAfter(today())) { "Can't log for a future day: $date" }
        entryRepository.setDayTotal(rule.uid, date, total, timeSource.nowMillis())
    }

    /** Undo of a quick log: removes what was added, or puts back what was removed. */
    suspend fun undo(result: QuickLogResult) {
        when (result) {
            is QuickLogResult.Added -> entryRepository.delete(result.entry.uid)

            is QuickLogResult.Removed -> with(result.entry) {
                entryRepository.log(ruleUid, day, amount, loggedAtMillis, note)
            }
        }
    }

    suspend fun deleteEntry(entryUid: String) = entryRepository.delete(entryUid)

    private suspend fun add(rule: UsageRule, amount: Int, day: LocalDate): GoalEntry {
        require(!day.isAfter(today())) { "Can't log for a future day: $day" }
        return entryRepository.log(rule.uid, day, amount, timeSource.nowMillis())
    }

    private suspend fun customRule(ruleId: Long): UsageRule? =
        ruleRepository.observeRule(ruleId).first()?.takeIf { it.target is RuleTarget.Custom }

    /**
     * The window a quick log or "−" works in: the whole period, or (REV-03, CMB-07) a repeat-count goal's current day
     * or week, the window its amount is for. Earlier days or weeks of the period are never seen as done or removed.
     * On a day a daily-unit goal isn't active this is still just today, so nothing outside today is touched.
     */
    private suspend fun window(rule: UsageRule): DateWindow? {
        val weekFields = userDataRepository.userPreferences.first().weekStart.weekFields(Locale.getDefault())
        return rule.unitPeriod.windowFor(today(), weekFields)
    }

    private fun today(): LocalDate = ClockSnapshot(timeSource.nowMillis(), timeSource.zone()).today
}
