package com.vkoukoutsas.taskmonium.feature.goals.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptions
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.feature.goals.AchievementsScreen
import com.vkoukoutsas.taskmonium.feature.goals.CombinedEditorScreen
import com.vkoukoutsas.taskmonium.feature.goals.GoalGroupsScreen
import com.vkoukoutsas.taskmonium.feature.goals.GoalTemplate
import com.vkoukoutsas.taskmonium.feature.goals.GoalsScreen
import com.vkoukoutsas.taskmonium.feature.goals.RuleEditorScreen
import kotlinx.serialization.Serializable

/**
 * The Goals tab. Since Direction B (D-5) all areas are one list; [domain] (a TrackingDomain name, from notification
 * and widget links) opens the **Combined** tab for COMBINED (C9) and the goals list otherwise.
 */
@Serializable
data class GoalsRoute(val domain: String? = null)

/**
 * GOAL-02 / FIT-13 editor. Property names are read by RuleEditorViewModel from SavedStateHandle: rename both together.
 * [ruleId] 0 = new rule; a new rule can be prefilled with an app ([packageName], DET-04), a category ([categoryId]) or
 * be a fitness goal ([domain] = FITNESS), or start from a [GoalTemplate] name ([template], UX-32).
 */
@Serializable
data class RuleEditorRoute(
    val ruleId: Long = 0,
    val packageName: String? = null,
    val categoryId: Long = 0,
    val domain: String? = null,
    val template: String? = null,
)

/** CMB-05: the combined goal editor; [ruleId] 0 = new ("Combine two goals"). */
@Serializable
data class CombinedEditorRoute(val ruleId: Long = 0)

fun NavController.navigateToCombinedEditor(ruleId: Long = 0) = navigate(CombinedEditorRoute(ruleId))

/** ACH-04: the Achievements page (Goals ⋮, a celebration or its notification). */
@Serializable
data object AchievementsRoute

fun NavController.navigateToAchievements(navOptions: NavOptions? = null) = navigate(AchievementsRoute, navOptions)

/** ACH-07: Goals ⋮ › Goal groups. */
@Serializable
data object GoalGroupsRoute

fun NavController.navigateToGoalGroups() = navigate(GoalGroupsRoute)

fun NavGraphBuilder.achievementsScreen(onBack: () -> Unit, onOpenGoal: (UsageRule) -> Unit = {}) {
    composable<AchievementsRoute> { AchievementsScreen(onBack = onBack, onOpenGoal = onOpenGoal) }
    composable<GoalGroupsRoute> { GoalGroupsScreen(onBack = onBack) }
}

fun NavController.navigateToGoals(domain: TrackingDomain? = null, navOptions: NavOptions? = null) =
    navigate(GoalsRoute(domain?.name), navOptions)

fun NavController.navigateToRuleEditor(
    ruleId: Long = 0,
    packageName: String? = null,
    categoryId: Long = 0,
    domain: TrackingDomain? = null,
    template: GoalTemplate? = null,
) = navigate(RuleEditorRoute(ruleId, packageName, categoryId, domain?.name, template?.name))

fun NavGraphBuilder.goalsScreen(
    onAddRule: (TrackingDomain) -> Unit,
    onEditRule: (Long) -> Unit,
    onGrantAccessClick: () -> Unit,
    onOpenFitness: () -> Unit,
    onUseTemplate: (GoalTemplate) -> Unit,
    onEditCombined: (Long) -> Unit = {},
    onOpenAchievements: () -> Unit = {},
    onOpenGroups: () -> Unit = {},
) {
    composable<GoalsRoute> { entry ->
        GoalsScreen(
            editorMessages = entry.savedStateHandle,
            onAddRule = onAddRule,
            onEditRule = onEditRule,
            onEditCombined = onEditCombined,
            onGrantAccessClick = onGrantAccessClick,
            onOpenFitness = onOpenFitness,
            onUseTemplate = onUseTemplate,
            onOpenAchievements = onOpenAchievements,
            onOpenGroups = onOpenGroups,
            openCombined = entry.toRoute<GoalsRoute>().domain == TrackingDomain.COMBINED.name,
        )
    }
}

/** [onClose] gets a confirmation ("Goal saved") for the previous screen, or null when closed without a change. */
fun NavGraphBuilder.ruleEditorScreen(onClose: (message: String?) -> Unit, onAddGoal: () -> Unit = {}) {
    composable<RuleEditorRoute> { RuleEditorScreen(onClose = onClose) }
    composable<CombinedEditorRoute> { CombinedEditorScreen(onClose = onClose, onAddGoal = onAddGoal) }
}
