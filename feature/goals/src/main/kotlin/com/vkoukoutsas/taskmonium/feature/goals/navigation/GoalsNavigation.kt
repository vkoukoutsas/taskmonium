package com.vkoukoutsas.taskmonium.feature.goals.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptions
import androidx.navigation.compose.composable
import com.vkoukoutsas.taskmonium.feature.goals.GoalsScreen
import com.vkoukoutsas.taskmonium.feature.goals.RuleEditorScreen
import kotlinx.serialization.Serializable

@Serializable
data object GoalsRoute

/**
 * GOAL-02 editor. Property names are read by RuleEditorViewModel from SavedStateHandle: rename both together.
 * [ruleId] 0 = new rule; a new rule can be prefilled with an app ([packageName], DET-04) or a category ([categoryId]).
 */
@Serializable
data class RuleEditorRoute(val ruleId: Long = 0, val packageName: String? = null, val categoryId: Long = 0)

fun NavController.navigateToGoals(navOptions: NavOptions? = null) = navigate(GoalsRoute, navOptions)

fun NavController.navigateToRuleEditor(ruleId: Long = 0, packageName: String? = null, categoryId: Long = 0) =
    navigate(RuleEditorRoute(ruleId, packageName, categoryId))

fun NavGraphBuilder.goalsScreen(onAddRule: () -> Unit, onEditRule: (Long) -> Unit, onGrantAccessClick: () -> Unit) {
    composable<GoalsRoute> {
        GoalsScreen(onAddRule = onAddRule, onEditRule = onEditRule, onGrantAccessClick = onGrantAccessClick)
    }
}

fun NavGraphBuilder.ruleEditorScreen(onClose: () -> Unit) {
    composable<RuleEditorRoute> { RuleEditorScreen(onClose = onClose) }
}
