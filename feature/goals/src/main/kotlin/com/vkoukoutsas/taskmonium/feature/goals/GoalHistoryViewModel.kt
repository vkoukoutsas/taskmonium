package com.vkoukoutsas.taskmonium.feature.goals

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.repository.AchievementRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.domain.ObserveGoalHistoryUseCase
import com.vkoukoutsas.taskmonium.core.model.GoalHistory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** GOAL-03: the history card of the goal open in the editor (none for a new goal); ACH-04: its achievements card. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class GoalHistoryViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    rules: UsageRuleRepository,
    observeHistory: ObserveGoalHistoryUseCase,
    achievements: AchievementRepository,
) : ViewModel() {
    private val ruleId: Long = savedStateHandle.get<Long>(RuleEditorViewModel.KEY_RULE) ?: 0L

    private val ruleUid = rules.observeRule(ruleId)
        .map { it?.uid?.takeIf(String::isNotBlank) }
        .distinctUntilChanged()

    val history: StateFlow<GoalHistory?> = ruleUid
        .flatMapLatest { uid -> if (uid == null) flowOf(null) else observeHistory(uid) }
        .map { history -> history?.takeIf { it.recent.isNotEmpty() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val badges: StateFlow<GoalBadges?> = ruleUid
        .flatMapLatest { uid ->
            if (uid == null) {
                flowOf(null)
            } else {
                combine(observeHistory(uid), achievements.observeAll()) { history, all ->
                    GoalBadges.of(uid, all, history.reached, hasResults = history.recent.isNotEmpty())
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
