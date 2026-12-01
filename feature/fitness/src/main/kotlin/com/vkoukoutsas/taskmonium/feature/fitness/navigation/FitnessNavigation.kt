package com.vkoukoutsas.taskmonium.feature.fitness.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptions
import androidx.navigation.compose.composable
import com.vkoukoutsas.taskmonium.feature.fitness.ActivityDetailScreen
import com.vkoukoutsas.taskmonium.feature.fitness.FitnessScreen
import kotlinx.serialization.Serializable

/** FIT-08: the Fitness tab. */
@Serializable
data object FitnessRoute

/** FIT-09. [id] is read by ActivityDetailViewModel from SavedStateHandle: rename both together. */
@Serializable
data class ActivityDetailRoute(val id: String)

fun NavController.navigateToFitness(navOptions: NavOptions? = null) = navigate(FitnessRoute, navOptions)

fun NavController.navigateToActivityDetail(id: String) = navigate(ActivityDetailRoute(id))

fun NavGraphBuilder.fitnessScreen(
    onActivityClick: (id: String) -> Unit,
    onEditRule: (ruleId: Long) -> Unit,
    onAddGoal: () -> Unit,
) {
    composable<FitnessRoute> { entry ->
        FitnessScreen(onActivityClick, onEditRule, onAddGoal, editorMessages = entry.savedStateHandle)
    }
}

fun NavGraphBuilder.activityDetailScreen(onBack: () -> Unit) {
    composable<ActivityDetailRoute> { ActivityDetailScreen(onBack = onBack) }
}
