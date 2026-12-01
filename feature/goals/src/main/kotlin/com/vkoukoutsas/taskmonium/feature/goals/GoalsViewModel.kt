package com.vkoukoutsas.taskmonium.feature.goals

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.GoalEntryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.domain.LogCustomGoalUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveRuleProgressUseCase
import com.vkoukoutsas.taskmonium.core.domain.QuickLogResult
import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncStatus
import com.vkoukoutsas.taskmonium.core.model.GoalEntry
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.customName
import com.vkoukoutsas.taskmonium.core.model.formatAmount
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import javax.inject.Inject

sealed interface GoalsUiState {
    data object Loading : GoalsUiState

    data class Success(
        /** Every rule of both areas with today's progress, in the user's order (GOAL-15), new ones last. */
        val allItems: List<RuleProgressItem>,
        val today: LocalDate,
        /** The tab shown: Screen time or Fitness (FIT-13). */
        val domain: TrackingDomain,
        /** Without usage access nothing can be measured: progress is hidden, never shown as zero (GOAL-01). */
        val hasUsageAccess: Boolean,
        val lastRefreshedAt: Long?,
        /** No successful refresh for a while: today's numbers may be behind. */
        val isStale: Boolean,
        val fitness: FitnessSyncStatus? = null,
        /** GOAL-15: rule uids in the user's order; empty until the user reorders. */
        val order: List<String> = emptyList(),
        /** GOAL-15: the reorder list is shown instead of tiles and sections. */
        val reordering: Boolean = false,
        /** CUS-10: archived custom goals, newest first; shown from ⋮ on the Personal tab. */
        val archived: List<UsageRule> = emptyList(),
        val showsArchived: Boolean = false,
        /** CUS-07: the custom goal whose log sheet is open. */
        val logSheet: RuleProgressItem? = null,
    ) : GoalsUiState {
        /** Every rule of the shown tab, including completed one-off goals. */
        private val tabItems: List<RuleProgressItem> get() = allItems.filter { it.domain == domain }

        /** CUS-10: one-off goals done before today: in the collapsed "Completed" section, newest first. */
        val completed: List<RuleProgressItem>
            get() = tabItems.filter { it.isCompletedBefore(today) }.sortedByDescending { it.progress.lastEntryDay }

        /** The rules of the shown tab, without completed one-off goals. */
        val items: List<RuleProgressItem> get() = tabItems.filterNot { it.isCompletedBefore(today) }

        /** CUS-01 (D1): Screen time | Fitness (when turned on) | Personal. */
        val domains: List<TrackingDomain>
            get() = TrackingDomain.entries.filter { it != TrackingDomain.FITNESS || fitness?.enabled == true }

        val showsDomainTabs: Boolean get() = domains.size > 1

        val isPersonal: Boolean get() = domain == TrackingDomain.CUSTOM

        /**
         * Screen time is measured with usage access; fitness when Health Connect is connected or data exists; custom
         * goals are logged in the app, so always.
         */
        val measured: Boolean
            get() = when (domain) {
                TrackingDomain.SCREEN_TIME -> hasUsageAccess
                TrackingDomain.FITNESS -> fitness?.connected != false
                TrackingDomain.CUSTOM -> true
            }

        private val active get() = items.filter { it.progress.status !in INACTIVE }

        /** CUS-06: Personal tab: recurring goals (today's, this week's…) and one-off goals, each with its section. */
        val recurring: List<RuleProgressItem> get() = active.filter { it.rule.period !is RulePeriod.Once }
        val oneOff: List<RuleProgressItem> get() = active.filter { it.rule.period is RulePeriod.Once }
        val limits: List<RuleProgressItem> get() = active.filter { it.rule.type.isCap }
        val goals: List<RuleProgressItem> get() = active.filter { it.rule.type == RuleType.MIN_GOAL }
        val notToday: List<RuleProgressItem> get() = items.filter { it.progress.status == RuleStatus.NOT_ACTIVE_TODAY }
        val paused: List<RuleProgressItem> get() = items.filter { it.progress.status == RuleStatus.PAUSED }

        /** "2 of 3 limits respected" (GOAL-04 wording). */
        val limitsRespected: Int get() = limits.count { it.progress.status != RuleStatus.EXCEEDED }
        val goalsReached: Int get() = goals.count { it.progress.status == RuleStatus.REACHED }

        /** GOAL-15: the user has put this tab's rules in an order of their own. */
        val hasUserOrder: Boolean get() = items.any { it.rule.uid in order }

        /**
         * GOAL-14: the ring at the top: the first running rule in the user's order (creation order until the user
         * reorders). Null when nothing runs today.
         */
        val hero: RuleProgressItem? get() = items.firstOrNull { it.progress.status !in INACTIVE }

        /**
         * GOAL-13 / GOAL-16: every other rule of the tab as a tile, goals and limits mixed: in the user's order when
         * set (GOAL-15), otherwise most urgent first.
         */
        val tiles: List<RuleProgressItem>
            get() = items.filter { it != hero }.let { if (hasUserOrder) it else tileOrder(it) }
    }
}

/** GOAL-15: [items] in [order] (rule uids); rules not in it (new ones) follow in creation order. Stable. */
internal fun applyUserOrder(items: List<RuleProgressItem>, order: List<String>): List<RuleProgressItem> {
    if (order.isEmpty()) return items
    val position = order.withIndex().associate { (index, uid) -> uid to index }
    return items.sortedBy { position[it.rule.uid] ?: Int.MAX_VALUE }
}

private val INACTIVE = setOf(RuleStatus.PAUSED, RuleStatus.NOT_ACTIVE_TODAY)

/** CUS-10 (D5): a one-off goal reached on an earlier day; reached today it stays in the list until tomorrow. */
private fun RuleProgressItem.isCompletedBefore(today: LocalDate): Boolean = rule.period is RulePeriod.Once &&
    progress.status == RuleStatus.REACHED &&
    progress.lastEntryDay?.isBefore(today) != false

/**
 * GOAL-16: over a limit or overdue, near a limit, goals in progress, limits on track, reached goals, then not active
 * today and paused. Stable, so rules with the same urgency keep creation order.
 */
internal fun tileOrder(items: List<RuleProgressItem>): List<RuleProgressItem> = items.sortedBy { item ->
    when (item.progress.status) {
        RuleStatus.EXCEEDED, RuleStatus.OVERDUE -> Urgency.OVER
        RuleStatus.WARNING -> Urgency.NEAR
        RuleStatus.ON_TRACK -> if (item.rule.type == RuleType.MIN_GOAL) Urgency.GOAL_TO_DO else Urgency.LIMIT_FINE
        RuleStatus.REACHED -> Urgency.REACHED
        RuleStatus.NOT_ACTIVE_TODAY -> Urgency.NOT_TODAY
        RuleStatus.PAUSED -> Urgency.PAUSED
    }
}

/** Most urgent first; the declaration order is the tile order. */
private enum class Urgency { OVER, NEAR, GOAL_TO_DO, LIMIT_FINE, REACHED, NOT_TODAY, PAUSED }

sealed interface GoalsEvent {
    data object Resumed : GoalsEvent
    data object Refresh : GoalsEvent
    data class SelectDomain(val domain: TrackingDomain) : GoalsEvent

    /** GOAL-15: show or leave the reorder list of the shown tab. */
    data class SetReordering(val reordering: Boolean) : GoalsEvent

    /** GOAL-15: the shown tab's rules in their new order, top first. Saved right away. */
    data class SaveOrder(val ruleIds: List<Long>) : GoalsEvent

    /** CUS-06 (D2): the ✓ / + button of a custom goal. */
    data class QuickLog(val ruleId: Long) : GoalsEvent

    /** The snackbar's "Undo" after a quick log. */
    data class Undo(val result: QuickLogResult) : GoalsEvent

    /** CUS-07: open (a rule id) or close (null) the log sheet. */
    data class ShowLogSheet(val ruleId: Long?) : GoalsEvent

    /** Log sheet: "+", and "Log for yesterday" with [daysAgo] = 1. */
    data class Log(val ruleId: Long, val amount: Int, val daysAgo: Long = 0) : GoalsEvent

    /** Log sheet "−": removes the newest entry of the current window. */
    data class RemoveLatest(val ruleId: Long) : GoalsEvent

    /** Log sheet "Set amount": today's entries become [total]. */
    data class SetTodayTotal(val ruleId: Long, val total: Int) : GoalsEvent

    data class DeleteEntry(val entryUid: String) : GoalsEvent

    /** UX-16: "Undo" after deleting an entry in the log sheet puts it back (same day and amount). */
    data class RestoreEntry(val entry: GoalEntry) : GoalsEvent

    /** UX-22: the system prompt for notifications was shown; remembered across restarts. */
    data object NotificationPermissionAsked : GoalsEvent

    /** CUS-10: show or leave the archived goals. */
    data class ShowArchived(val show: Boolean) : GoalsEvent

    data class Restore(val ruleId: Long) : GoalsEvent

    /** CUS-10: "Do again" on a completed one-off goal: a copy starting today. */
    data class DoAgain(val ruleId: Long) : GoalsEvent

    /** UX-31: "Undo" after Restore archives the goal again, at its old time. */
    data class Rearchive(val ruleId: Long, val archivedAtMillis: Long) : GoalsEvent

    /** UX-31: "Undo" after Do again removes the new copy. */
    data class DeleteCopy(val ruleId: Long) : GoalsEvent
}

/** One-shot messages for the snackbar, each with an Undo (UX-31). */
sealed interface GoalsMessage {
    val text: String
    val undo: GoalsEvent

    /** After a quick log: "Logged 1 glass" with Undo. */
    data class Logged(override val text: String, val result: QuickLogResult) : GoalsMessage {
        override val undo: GoalsEvent get() = GoalsEvent.Undo(result)
    }

    /** After Restore or Do again: "Restored Vitamin D". */
    data class Changed(override val text: String, override val undo: GoalsEvent) : GoalsMessage
}

/**
 * GOAL-01 / FIT-13 / CUS-06: today's progress for every goal and limit, split into Screen time, Fitness and Personal.
 * The tab shown is kept in SavedStateHandle; [KEY_DOMAIN] from the route (a notification tap) picks the first one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
@Suppress("TooManyFunctions")
class GoalsViewModel @Inject constructor(
    private val usageRepository: UsageRepository,
    observeRuleProgress: ObserveRuleProgressUseCase,
    observeClock: ObserveClockUseCase,
    private val fitnessRepository: FitnessRepository,
    private val ruleRepository: UsageRuleRepository,
    private val logCustomGoal: LogCustomGoalUseCase,
    private val entryRepository: GoalEntryRepository,
    private val userDataRepository: UserDataRepository,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    /** UX-22: the notification permission was requested before, also in an earlier run of the app. */
    val notificationPermissionAsked: StateFlow<Boolean> = userDataRepository.notificationPermissionAsked
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val hasAccess = MutableStateFlow(usageRepository.hasUsageAccess())
    private val reordering = MutableStateFlow(false)
    private val showsArchived = MutableStateFlow(false)
    private val logSheetRuleId = MutableStateFlow<Long?>(null)
    private val messageChannel = Channel<GoalsMessage>(Channel.BUFFERED)
    private var refreshing = false

    val messages: Flow<GoalsMessage> = messageChannel.receiveAsFlow()

    private val domain = savedStateHandle.getStateFlow<String?>(KEY_DOMAIN, null).map { name ->
        TrackingDomain.entries.firstOrNull { it.name == name } ?: TrackingDomain.SCREEN_TIME
    }

    private val archived = ruleRepository.observeRules().map { rules ->
        rules.filter { it.domain == TrackingDomain.CUSTOM && it.isArchived }.sortedByDescending { it.archivedAt }
    }

    private val custom = combine(archived, showsArchived, logSheetRuleId, ::Triple)

    val uiState: StateFlow<GoalsUiState> = observeClock(ticks).flatMapLatest { snapshot ->
        combine(
            observeRuleProgress(snapshot),
            combine(hasAccess, usageRepository.lastRefreshedAt, ::Pair),
            fitnessRepository.status,
            combine(domain, ruleRepository.observeRuleOrder(), reordering, ::Triple),
            custom,
        ) { items, (access, lastRefreshed), fitness, (shown, order, reorder), (archivedRules, showArchived, sheetId) ->
            GoalsUiState.Success(
                allItems = applyUserOrder(items, order),
                order = order,
                reordering = reorder,
                today = snapshot.today,
                domain = if (shown == TrackingDomain.FITNESS && !fitness.enabled) TrackingDomain.SCREEN_TIME else shown,
                hasUsageAccess = access,
                lastRefreshedAt = lastRefreshed,
                isStale = lastRefreshed == null || snapshot.nowMillis - lastRefreshed > STALE_AFTER_MILLIS,
                fitness = fitness,
                archived = archivedRules,
                showsArchived = showArchived,
                logSheet = sheetId?.let { id -> items.firstOrNull { it.rule.id == id } },
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GoalsUiState.Loading)

    /** CUS-07: the entries of the open log sheet's current window, newest first. */
    val logEntries: StateFlow<List<GoalEntry>> = uiState
        .map { state -> (state as? GoalsUiState.Success)?.logSheet?.let { it.rule.uid to it.progress.window } }
        .distinctUntilChanged()
        .flatMapLatest { sheet ->
            val (uid, window) = sheet ?: return@flatMapLatest flowOf(emptyList())
            if (window == null) flowOf(emptyList()) else entryRepository.observeEntries(uid, window)
        }
        .map { entries -> entries.sortedByDescending { it.loggedAtMillis } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    @Suppress("CyclomaticComplexMethod")
    fun onEvent(event: GoalsEvent) {
        when (event) {
            GoalsEvent.Resumed -> {
                ticks.tryEmit(Unit)
                refresh()
            }

            GoalsEvent.Refresh -> refresh()

            is GoalsEvent.SelectDomain -> {
                reordering.value = false
                showsArchived.value = false
                savedStateHandle[KEY_DOMAIN] = event.domain.name
            }

            is GoalsEvent.SetReordering -> reordering.value = event.reordering

            is GoalsEvent.SaveOrder -> saveOrder(event.ruleIds)

            is GoalsEvent.QuickLog -> quickLog(event.ruleId)

            is GoalsEvent.Undo -> write { logCustomGoal.undo(event.result) }

            is GoalsEvent.ShowLogSheet -> logSheetRuleId.value = event.ruleId

            is GoalsEvent.Log -> write { logCustomGoal.log(event.ruleId, event.amount, daysAgo(event.daysAgo)) }

            is GoalsEvent.RemoveLatest -> write { logCustomGoal.removeLatest(event.ruleId) }

            is GoalsEvent.SetTodayTotal -> write { logCustomGoal.setDayTotal(event.ruleId, event.total) }

            is GoalsEvent.DeleteEntry -> write { logCustomGoal.deleteEntry(event.entryUid) }

            is GoalsEvent.RestoreEntry -> write { logCustomGoal.undo(QuickLogResult.Removed(event.entry)) }

            GoalsEvent.NotificationPermissionAsked ->
                viewModelScope.launch { userDataRepository.setNotificationPermissionAsked() }

            is GoalsEvent.ShowArchived -> showsArchived.value = event.show

            is GoalsEvent.Restore -> restore(event.ruleId)

            is GoalsEvent.DoAgain -> doAgain(event.ruleId)

            is GoalsEvent.Rearchive -> write { ruleRepository.setArchived(event.ruleId, event.archivedAtMillis) }

            is GoalsEvent.DeleteCopy -> write { ruleRepository.deleteRule(event.ruleId) }
        }
    }

    private fun quickLog(ruleId: Long) {
        val name = (uiState.value as? GoalsUiState.Success)?.allItems?.firstOrNull { it.rule.id == ruleId }?.rule
        viewModelScope.launch {
            val result = logCustomGoal.quickLog(ruleId) ?: return@launch
            ticks.tryEmit(Unit)
            name?.let { messageChannel.send(GoalsMessage.Logged(loggedText(it, result), result)) }
        }
    }

    /** A completed one-off goal again from today, with a due day as far away as before. */
    @Suppress("ReturnCount")
    private fun doAgain(ruleId: Long) {
        val state = uiState.value as? GoalsUiState.Success ?: return
        val rule = state.allItems.firstOrNull { it.rule.id == ruleId }?.rule ?: return
        val period = rule.period as? RulePeriod.Once ?: return
        val due = period.due?.let { state.today.plusDays(ChronoUnit.DAYS.between(period.start, it)) }
        viewModelScope.launch {
            val copy = rule.copy(id = 0, uid = "", period = RulePeriod.Once(state.today, due))
            val copyId = ruleRepository.saveRule(copy)
            ticks.tryEmit(Unit)
            val undo = GoalsEvent.DeleteCopy(copyId)
            messageChannel.send(GoalsMessage.Changed("Added ${rule.customName} again", undo))
        }
    }

    private fun restore(ruleId: Long) {
        val rule = (uiState.value as? GoalsUiState.Success)?.archived?.firstOrNull { it.id == ruleId }
        viewModelScope.launch {
            ruleRepository.setArchived(ruleId, null)
            ticks.tryEmit(Unit)
            val archivedAt = rule?.archivedAt ?: return@launch
            val undo = GoalsEvent.Rearchive(ruleId, archivedAt)
            messageChannel.send(GoalsMessage.Changed("Restored ${rule.customName}", undo))
        }
    }

    private fun daysAgo(days: Long): LocalDate? =
        (uiState.value as? GoalsUiState.Success)?.today?.minusDays(days)?.takeIf { days > 0 }

    private fun write(block: suspend () -> Unit) {
        viewModelScope.launch {
            block()
            ticks.tryEmit(Unit)
        }
    }

    /** The tab's new order first, then the other tab's rules in their current order, so both tabs keep theirs. */
    private fun saveOrder(ruleIds: List<Long>) {
        val state = uiState.value as? GoalsUiState.Success ?: return
        val byId = state.allItems.associateBy { it.rule.id }
        val moved = ruleIds.mapNotNull { byId[it]?.rule?.uid }
        val others = state.allItems.map { it.rule.uid }.filterNot { it in moved }
        viewModelScope.launch { ruleRepository.setRuleOrder((moved + others).filter { it.isNotBlank() }) }
    }

    private fun refresh() {
        hasAccess.value = usageRepository.hasUsageAccess()
        if (refreshing) return
        refreshing = true
        viewModelScope.launch {
            try {
                if (hasAccess.value && usageRepository.refresh() == IngestResult.NoUsageAccess) hasAccess.value = false
                fitnessRepository.refreshConnection()
                fitnessRepository.sync()
            } finally {
                refreshing = false
                ticks.tryEmit(Unit)
            }
        }
    }

    companion object {
        /** Same as the usage screen: two missed hourly runs. */
        const val STALE_AFTER_MILLIS = 2 * 60 * 60 * 1000L

        /** Route argument and saved tab: SCREEN_TIME, FITNESS or CUSTOM. */
        const val KEY_DOMAIN = "domain"
    }
}

/** Snackbar text of a quick log: "Done: Vitamin D", "Logged 2 glasses", "Unchecked Vitamin D". */
internal fun loggedText(rule: UsageRule, result: QuickLogResult): String {
    val check = (rule.target as? RuleTarget.Custom)?.kind == CustomKind.CHECK
    return when (result) {
        is QuickLogResult.Added -> if (check) {
            "Done: ${rule.customName}"
        } else {
            "Logged ${rule.formatAmount(result.entry.amount.toLong())}"
        }

        is QuickLogResult.Removed -> if (check) {
            "Unchecked ${rule.customName}"
        } else {
            "Removed ${rule.formatAmount(result.entry.amount.toLong())}"
        }
    }
}
