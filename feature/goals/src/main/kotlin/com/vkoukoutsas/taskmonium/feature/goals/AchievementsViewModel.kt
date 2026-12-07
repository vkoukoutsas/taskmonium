package com.vkoukoutsas.taskmonium.feature.goals

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.repository.AchievementRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.domain.EarnAchievementsUseCase
import com.vkoukoutsas.taskmonium.core.domain.EarnAchievementsUseCase.GoalMilestone
import com.vkoukoutsas.taskmonium.core.model.Achievement
import com.vkoukoutsas.taskmonium.core.model.AchievementKind
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** ACH-04: the Achievements page. */
sealed interface AchievementsUiState {
    data object Loading : AchievementsUiState

    data class Success(
        val total: Int,
        /** "Next up": goals closest to their next milestone. */
        val next: List<GoalMilestone>,
        val sections: List<AchievementSection>,
        /** REV-25: the goals that still exist (not archived), by uid; a row of one of them opens it. */
        val goals: Map<String, UsageRule> = emptyMap(),
    ) : AchievementsUiState
}

/** A titled list of achievements, newest first. */
data class AchievementSection(@param:StringRes val titleRes: Int, val achievements: List<Achievement>)

@HiltViewModel
class AchievementsViewModel @Inject constructor(
    private val achievements: AchievementRepository,
    private val earn: EarnAchievementsUseCase,
    rules: UsageRuleRepository,
) : ViewModel() {
    private val next = MutableStateFlow<List<GoalMilestone>?>(null)

    val uiState: StateFlow<AchievementsUiState> = combine(
        achievements.observeAll(),
        next,
        rules.observeRules(),
    ) { all, upcoming, ruleList ->
        if (upcoming == null) {
            AchievementsUiState.Loading
        } else {
            AchievementsUiState.Success(
                total = all.size,
                next = upcoming.take(NEXT_SHOWN),
                sections = sections(all),
                goals = openableGoals(ruleList),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AchievementsUiState.Loading)

    init {
        viewModelScope.launch {
            next.value = earn.progress()
            // Seen here: no snackbar or notification for them later (A-ACH-10).
            val pending = achievements.uncelebrated()
            if (pending.isNotEmpty()) achievements.markCelebrated(pending.map { it.uid })
        }
    }

    companion object {
        private const val NEXT_SHOWN = 5

        /** REV-25: the goals an achievement row can open: existing, not archived, with a uid. */
        fun openableGoals(rules: List<UsageRule>): Map<String, UsageRule> =
            rules.filter { it.uid.isNotBlank() && !it.isArchived }.associateBy { it.uid }

        /** Goals, perfect periods and runs; newest first, the bigger milestone first on the same day. */
        fun sections(all: List<Achievement>): List<AchievementSection> {
            val order = compareByDescending<Achievement> { it.earnedDay }.thenByDescending { it.threshold }
            fun section(@StringRes titleRes: Int, vararg kinds: AchievementKind) =
                AchievementSection(titleRes, all.filter { it.kind in kinds }.sortedWith(order))
            return listOf(
                section(R.string.goals_ach_section_goals, AchievementKind.COMPLETIONS, AchievementKind.STREAK),
                section(R.string.goals_ach_section_perfect_days, AchievementKind.PERFECT_DAYS),
                section(
                    R.string.goals_ach_section_perfect_weeks_months,
                    AchievementKind.PERFECT_WEEKS,
                    AchievementKind.PERFECT_MONTHS,
                ),
                section(R.string.goals_ach_section_runs, AchievementKind.PERFECT_RUN),
            ).filter { it.achievements.isNotEmpty() }
        }
    }
}
