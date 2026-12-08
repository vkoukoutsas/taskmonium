package com.vkoukoutsas.taskmonium.feature.goals

import android.content.res.Resources
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.data.repository.AchievementRepository
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.GoalEntryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.GoalGroupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.domain.FinalizeRuleResultsUseCase
import com.vkoukoutsas.taskmonium.core.domain.LogCustomGoalUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveGoalHistoryUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveRuleProgressUseCase
import com.vkoukoutsas.taskmonium.core.domain.QuickLogResult
import com.vkoukoutsas.taskmonium.core.domain.RefreshCoordinator
import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.model.Achievement
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.FitnessSyncStatus
import com.vkoukoutsas.taskmonium.core.model.GoalEntry
import com.vkoukoutsas.taskmonium.core.model.GoalGroup
import com.vkoukoutsas.taskmonium.core.model.GoalHistory
import com.vkoukoutsas.taskmonium.core.model.LastSeenProgress
import com.vkoukoutsas.taskmonium.core.model.ResultsProgress
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.customName
import com.vkoukoutsas.taskmonium.core.ui.formatAmount
import com.vkoukoutsas.taskmonium.core.ui.isSingleCheck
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

    /**
     * Direction B (D-5): one list for every area. Screen time, fitness and personal goals are tiles in one grid; the
     * area is a property of a goal (its icon), not a tab.
     */
    data class Success(
        /** Every goal of every area with today's progress, in the user's order (GOAL-15), new ones last. */
        val allItems: List<RuleProgressItem>,
        val today: LocalDate,
        /** Without usage access nothing can be measured: progress is hidden, never shown as zero (GOAL-01). */
        val hasUsageAccess: Boolean,
        val lastRefreshedAt: Long?,
        /** No successful refresh for a while: today's numbers may be behind. */
        val isStale: Boolean,
        val fitness: FitnessSyncStatus? = null,
        /** GOAL-15: goal uids in the user's order, one order for all areas; empty until the user reorders. */
        val order: List<String> = emptyList(),
        /** GOAL-15: the reorder list is shown instead of the tiles. */
        val reordering: Boolean = false,
        /** CUS-10: archived personal goals, newest first; shown from ⋮. */
        val archived: List<UsageRule> = emptyList(),
        val showsArchived: Boolean = false,
        /** CUS-07: the personal goal whose log sheet is open. */
        val logSheet: RuleProgressItem? = null,
        /** C9: the "Goals" or the "Combined" tab. */
        val tab: GoalsTab = GoalsTab.GOALS,
        /** GOAL-18 / GOAL-19: the goal history being worked out (a banner with the percent); null otherwise. */
        val history: ResultsProgress? = null,
        /** GOAL-17: the hero ring's value when the tab was last left. */
        val lastSeenHero: LastSeenProgress? = null,
        /** REV-24: a refresh is running (pull-to-refresh shows its indicator while this is true). */
        val isRefreshing: Boolean = false,
        /** REV-25: the user's goal groups; the filter chips show when there is at least one. */
        val groups: List<GoalGroup> = emptyList(),
        /** REV-25: the group uid the Goals tab is filtered to, null = all goals. */
        val selectedGroup: String? = null,
    ) : GoalsUiState {
        /** The chosen group when it still exists (a deleted group falls back to "All"). */
        val activeGroup: GoalGroup? get() = groups.firstOrNull { it.uid == selectedGroup }

        /** The areas goals can be in: Screen time, Fitness (when turned on), Personal (CUS-01). Not Combined (C9). */
        val domains: List<TrackingDomain>
            get() = TrackingDomain.entries.filter {
                it != TrackingDomain.COMBINED && (it != TrackingDomain.FITNESS || fitness?.enabled == true)
            }

        /** C9: combined goals on their own tab; every other area on the Goals tab. */
        private val shown: List<RuleProgressItem>
            get() = when (tab) {
                GoalsTab.GOALS -> allItems.filter {
                    it.domain in domains && (activeGroup?.let { group -> it.rule.uid in group.ruleUids } ?: true)
                }

                GoalsTab.COMBINED -> allItems.filter { it.domain == TrackingDomain.COMBINED }
            }

        /** CUS-10: one-off goals done before today: in the collapsed "Completed" group, newest first. */
        val completed: List<RuleProgressItem>
            get() = shown.filter { it.isCompletedBefore(today) }.sortedByDescending { it.progress.lastEntryDay }

        /** Every goal shown, without completed one-off goals, in the user's order. */
        val items: List<RuleProgressItem> get() = shown.filterNot { it.isCompletedBefore(today) }

        /** Goals that don't run today and paused goals: one collapsed "Not today & paused" group (UX-14 A). */
        val inactive: List<RuleProgressItem> get() = items.filter { it.progress.status in INACTIVE }

        /** At least one goal of [domain] is shown: its banners (usage access, Health Connect) are relevant. */
        fun has(domain: TrackingDomain): Boolean = items.any { it.domain == domain }

        /**
         * Screen time is measured with usage access; fitness when Health Connect is connected or data exists;
         * personal goals are logged in the app, so always.
         */
        fun measured(domain: TrackingDomain): Boolean = when (domain) {
            TrackingDomain.SCREEN_TIME -> hasUsageAccess

            TrackingDomain.FITNESS -> fitness?.connected != false

            TrackingDomain.CUSTOM -> true

            // CMB-02: each part is measured (or not) on its own; "No data yet" comes from the parts.
            TrackingDomain.COMBINED -> true
        }

        /** GOAL-15: the user has put the goals in an order of their own. */
        val hasUserOrder: Boolean get() = items.any { it.rule.uid in order }

        /**
         * GOAL-14: the ring at the top: the first running goal in the user's order (creation order until the user
         * reorders). Null when nothing runs today.
         */
        val hero: RuleProgressItem? get() = items.firstOrNull { it.progress.status !in INACTIVE }

        /**
         * GOAL-17: what the hero gained since the tab was last left, in the same window; null for a goal without a
         * number (single check, combined) or without data.
         */
        val heroGain: Long?
            get() = hero?.takeIf {
                measured(it.domain) && it.progress.hasData && !it.rule.isSingleCheck && it.parts.isEmpty()
            }?.let { lastSeenHero?.gainOf(it.progress) }

        /**
         * GOAL-13 / GOAL-16: every other running goal as a tile, all areas mixed: in the user's order when set
         * (GOAL-15), otherwise most urgent first. UX-14 A: all of them in one grid, no pages.
         */
        val tiles: List<RuleProgressItem>
            get() = items.filter { it != hero && it.progress.status !in INACTIVE }
                .let { if (hasUserOrder) it else tileOrder(it) }
    }
}

/** GOAL-15: [items] in [order] (rule uids); rules not in it (new ones) follow in creation order. Stable. */
internal fun applyUserOrder(items: List<RuleProgressItem>, order: List<String>): List<RuleProgressItem> {
    if (order.isEmpty()) return items
    val position = order.withIndex().associate { (index, uid) -> uid to index }
    return items.sortedBy { position[it.rule.uid] ?: Int.MAX_VALUE }
}

/** C9: the Goals tab's two tabs. */
enum class GoalsTab { GOALS, COMBINED }

private val INACTIVE = setOf(RuleStatus.PAUSED, RuleStatus.NOT_ACTIVE_TODAY)

/**
 * CUS-10 (D5): a one-off goal reached on an earlier day; reached today it stays in the list until tomorrow.
 * CMB-02: a dated combined goal is done once its day has passed, reached or missed.
 */
private fun RuleProgressItem.isCompletedBefore(today: LocalDate): Boolean {
    val once = rule.period as? RulePeriod.Once ?: return false
    return if (rule.target is RuleTarget.Combined) {
        (once.due ?: once.start).isBefore(today)
    } else {
        progress.status == RuleStatus.REACHED && progress.lastEntryDay?.isBefore(today) != false
    }
}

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

    /** GOAL-17: the tab was left (paused): the hero's value becomes the next visit's "since last open" baseline. */
    data object Left : GoalsEvent

    /** GOAL-15: show or leave the reorder list. */
    data class SetReordering(val reordering: Boolean) : GoalsEvent

    /** GOAL-15: the goals in their new order, top first. Saved right away. */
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

    /** C9: the Goals or the Combined tab. */
    data class SelectTab(val tab: GoalsTab) : GoalsEvent

    /** REV-25: filter the Goals tab to a group (null = all). */
    data class SelectGroup(val uid: String?) : GoalsEvent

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

/** One-shot messages for the snackbar, with an Undo (UX-31) or, for a celebration, "See". */
sealed interface GoalsMessage {
    val undo: GoalsEvent?

    /** After a quick log: "Logged 1 glass" with Undo. */
    data class Logged(val rule: UsageRule, val result: QuickLogResult) : GoalsMessage {
        override val undo: GoalsEvent get() = GoalsEvent.Undo(result)
    }

    /** After Do again: "Added Vitamin D again". */
    data class AddedAgain(val name: String, override val undo: GoalsEvent) : GoalsMessage

    /** After Restore: "Restored Vitamin D". */
    data class Restored(val name: String, override val undo: GoalsEvent) : GoalsMessage

    /** ACH-04 (A7): "Achievement earned: Walk: 10 times" with See. */
    data class Earned(val achievements: List<Achievement>) : GoalsMessage {
        override val undo: GoalsEvent? get() = null
    }
}

/**
 * GOAL-01 / FIT-13 / CUS-06: today's progress for every goal of every area, in one list (Direction B, D-5).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
@Suppress("TooManyFunctions")
class GoalsViewModel @Inject constructor(
    private val usageRepository: UsageRepository,
    observeRuleProgress: ObserveRuleProgressUseCase,
    private val observeClock: ObserveClockUseCase,
    private val fitnessRepository: FitnessRepository,
    private val ruleRepository: UsageRuleRepository,
    private val logCustomGoal: LogCustomGoalUseCase,
    private val entryRepository: GoalEntryRepository,
    private val userDataRepository: UserDataRepository,
    private val finalizeResults: FinalizeRuleResultsUseCase,
    private val achievements: AchievementRepository,
    private val goalGroups: GoalGroupRepository,
    observeHistory: ObserveGoalHistoryUseCase,
    private val refresher: RefreshCoordinator,
) : ViewModel() {

    /** UX-22: the notification permission was requested before, also in an earlier run of the app. */
    val notificationPermissionAsked: StateFlow<Boolean> = userDataRepository.notificationPermissionAsked
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val ticks = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val hasAccess = MutableStateFlow(usageRepository.hasUsageAccess())
    private val reordering = MutableStateFlow(false)
    private val showsArchived = MutableStateFlow(false)
    private val logSheetRuleId = MutableStateFlow<Long?>(null)
    private val tab = MutableStateFlow(GoalsTab.GOALS)
    private val selectedGroup = MutableStateFlow<String?>(null)
    private val messageChannel = Channel<GoalsMessage>(Channel.BUFFERED)
    private val refreshing = MutableStateFlow(false)

    val messages: Flow<GoalsMessage> = messageChannel.receiveAsFlow()

    private val archived = ruleRepository.observeRules().map { rules ->
        rules.filter { it.domain in ARCHIVABLE && it.isArchived }.sortedByDescending { it.archivedAt }
    }

    private val custom = combine(archived, showsArchived, logSheetRuleId, tab, selectedGroup, ::ListState)

    val uiState: StateFlow<GoalsUiState> = observeClock(ticks).flatMapLatest { snapshot ->
        combine(
            observeRuleProgress(snapshot),
            combine(hasAccess, usageRepository.lastRefreshedAt, refreshing, ::Triple),
            combine(fitnessRepository.status, finalizeResults.progress, goalGroups.observeGroups(), ::Triple),
            combine(ruleRepository.observeRuleOrder(), reordering, userDataRepository.lastSeenHero, ::Triple),
            custom,
        ) {
                items,
                (access, lastRefreshed, isRefreshing),
                (fitness, history, groupList),
                (order, reorder, seen),
                (archivedRules, showArchived, sheetId, shownTab, groupUid),
            ->
            GoalsUiState.Success(
                allItems = applyUserOrder(items, order),
                order = order,
                reordering = reorder,
                today = snapshot.today,
                hasUsageAccess = access,
                lastRefreshedAt = lastRefreshed,
                isStale = lastRefreshed == null || snapshot.nowMillis - lastRefreshed > STALE_AFTER_MILLIS,
                fitness = fitness,
                archived = archivedRules,
                showsArchived = showArchived,
                logSheet = sheetId?.let { id -> items.firstOrNull { it.rule.id == id } },
                tab = shownTab,
                history = history,
                lastSeenHero = seen,
                isRefreshing = isRefreshing,
                groups = groupList,
                selectedGroup = groupUid,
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

    /** CUS-11: streaks and the last windows of the goal in the open log sheet. */
    val logHistory: StateFlow<GoalHistory?> = uiState
        .map { state -> (state as? GoalsUiState.Success)?.logSheet?.rule?.uid }
        .distinctUntilChanged()
        .flatMapLatest { uid -> if (uid.isNullOrBlank()) flowOf(null) else observeHistory(uid) }
        .map { history -> history?.takeIf { it.recent.isNotEmpty() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    @Suppress("CyclomaticComplexMethod")
    fun onEvent(event: GoalsEvent) {
        when (event) {
            GoalsEvent.Resumed -> {
                ticks.tryEmit(Unit)
                refresh(force = false)
            }

            GoalsEvent.Refresh -> refresh(force = true)

            GoalsEvent.Left -> rememberHero()

            is GoalsEvent.SetReordering -> reordering.value = event.reordering

            is GoalsEvent.SaveOrder -> saveOrder(event.ruleIds)

            is GoalsEvent.QuickLog -> quickLog(event.ruleId)

            is GoalsEvent.Undo -> write { logCustomGoal.undo(event.result) }

            is GoalsEvent.ShowLogSheet -> logSheetRuleId.value = event.ruleId

            is GoalsEvent.Log -> if (event.amount > 0 && event.daysAgo >= 0) {
                write { logCustomGoal.log(event.ruleId, event.amount, daysAgo(event.daysAgo)) }
            }

            is GoalsEvent.RemoveLatest -> write { logCustomGoal.removeLatest(event.ruleId) }

            is GoalsEvent.SetTodayTotal -> write { logCustomGoal.setDayTotal(event.ruleId, event.total) }

            is GoalsEvent.DeleteEntry -> write { logCustomGoal.deleteEntry(event.entryUid) }

            is GoalsEvent.RestoreEntry -> write { logCustomGoal.undo(QuickLogResult.Removed(event.entry)) }

            GoalsEvent.NotificationPermissionAsked ->
                viewModelScope.launch { userDataRepository.setNotificationPermissionAsked() }

            is GoalsEvent.ShowArchived -> showsArchived.value = event.show

            is GoalsEvent.SelectTab -> tab.value = event.tab

            is GoalsEvent.SelectGroup -> selectedGroup.value = event.uid

            is GoalsEvent.Restore -> restore(event.ruleId)

            is GoalsEvent.DoAgain -> doAgain(event.ruleId)

            is GoalsEvent.Rearchive -> write { ruleRepository.setArchived(event.ruleId, event.archivedAtMillis) }

            is GoalsEvent.DeleteCopy -> write { ruleRepository.deleteRule(event.ruleId) }
        }
    }

    private fun quickLog(ruleId: Long) {
        val rule = (uiState.value as? GoalsUiState.Success)?.allItems?.firstOrNull { it.rule.id == ruleId }?.rule
        viewModelScope.launch {
            val result = logCustomGoal.quickLog(ruleId) ?: return@launch
            rule?.let { messageChannel.send(GoalsMessage.Logged(it, result)) }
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
            val undo = GoalsEvent.DeleteCopy(copyId)
            messageChannel.send(GoalsMessage.AddedAgain(rule.customName, undo))
        }
    }

    private fun restore(ruleId: Long) {
        val rule = (uiState.value as? GoalsUiState.Success)?.archived?.firstOrNull { it.id == ruleId }
        viewModelScope.launch {
            ruleRepository.setArchived(ruleId, null)
            val archivedAt = rule?.archivedAt ?: return@launch
            val undo = GoalsEvent.Rearchive(ruleId, archivedAt)
            messageChannel.send(GoalsMessage.Restored(rule.customName, undo))
        }
    }

    private fun daysAgo(days: Long): LocalDate? {
        if (days <= 0) return null
        val today = (uiState.value as? GoalsUiState.Success)?.today ?: observeClock.snapshot().today
        return today.minusDays(days)
    }

    /** ARCH-07: no tick after a write; Room re-emits the changed tables to the open queries on its own. */
    private fun write(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    /** The new order first, then goals not in the list (completed one-offs) in their current order. */
    private fun saveOrder(ruleIds: List<Long>) {
        val state = uiState.value as? GoalsUiState.Success ?: return
        val byId = state.allItems.associateBy { it.rule.id }
        val moved = ruleIds.mapNotNull { byId[it]?.rule?.uid }
        val others = state.allItems.map { it.rule.uid }.filterNot { it in moved }
        viewModelScope.launch { ruleRepository.setRuleOrder((moved + others).filter { it.isNotBlank() }) }
    }

    private fun rememberHero() {
        val hero = (uiState.value as? GoalsUiState.Success)?.hero?.takeIf { it.progress.hasData } ?: return
        viewModelScope.launch { userDataRepository.setLastSeenHero(LastSeenProgress.of(hero.progress)) }
    }

    /** SYNC-01: opening reads only what is older than its limit (2 min / 30 min); pull-to-refresh always reads. */
    private fun refresh(force: Boolean) {
        hasAccess.value = usageRepository.hasUsageAccess()
        if (refreshing.value) return
        refreshing.value = true
        viewModelScope.launch {
            try {
                val usage = if (hasAccess.value) refresher.refreshUsage(force) else null
                if (usage == IngestResult.NoUsageAccess) hasAccess.value = false
                fitnessRepository.refreshConnection()
                refresher.syncFitness(force)
                // GOAL-20: store goal windows that became final (the first time: the whole history, GOAL-18).
                finalizeResults()
                celebrate()
            } finally {
                // ARCH-07: a run that stored data moves lastRefreshedAt, which the clock follows.
                refreshing.value = false
            }
        }
    }

    /** ACH-04 (A7): what was earned and not celebrated yet, as one snackbar; then it is celebrated. */
    private suspend fun celebrate() {
        val pending = achievements.uncelebrated()
        if (pending.isEmpty()) return
        achievements.markCelebrated(pending.map { it.uid })
        messageChannel.send(GoalsMessage.Earned(pending))
    }

    private data class ListState(
        val archived: List<UsageRule>,
        val showsArchived: Boolean,
        val logSheet: Long?,
        val tab: GoalsTab,
        val selectedGroup: String?,
    )

    companion object {
        /** CUS-10 / CMB-05: the areas whose goals can be archived. */
        private val ARCHIVABLE = setOf(TrackingDomain.CUSTOM, TrackingDomain.COMBINED)

        /** Same as the usage screen: two missed hourly runs. */
        const val STALE_AFTER_MILLIS = 2 * 60 * 60 * 1000L
    }
}

internal fun goalsMessageText(res: Resources, message: GoalsMessage): String = when (message) {
    is GoalsMessage.Logged -> loggedText(res, message.rule, message.result)
    is GoalsMessage.AddedAgain -> res.getString(R.string.goals_msg_added_again, message.name)
    is GoalsMessage.Restored -> res.getString(R.string.goals_msg_restored, message.name)
    is GoalsMessage.Earned -> celebrationMessageText(res, message.achievements)
}

/** Snackbar text of a quick log: "Done: Vitamin D", "Logged 2 glasses", "Unchecked Vitamin D". */
internal fun loggedText(res: Resources, rule: UsageRule, result: QuickLogResult): String {
    val check = (rule.target as? RuleTarget.Custom)?.kind == CustomKind.CHECK
    return when (result) {
        is QuickLogResult.Added -> if (check) {
            res.getString(R.string.goals_msg_logged_done, rule.customName)
        } else {
            res.getString(R.string.goals_msg_logged_amount, formatAmount(res, rule, result.entry.amount.toLong()))
        }

        is QuickLogResult.Removed -> if (check) {
            res.getString(R.string.goals_msg_logged_unchecked, rule.customName)
        } else {
            res.getString(R.string.goals_msg_logged_removed, formatAmount(res, rule, result.entry.amount.toLong()))
        }
    }
}
