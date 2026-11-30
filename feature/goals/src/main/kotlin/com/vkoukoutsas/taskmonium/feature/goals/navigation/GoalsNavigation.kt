package com.vkoukoutsas.taskmonium.feature.goals.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptions
import androidx.navigation.compose.composable
import com.vkoukoutsas.taskmonium.feature.goals.GoalsScreen
import kotlinx.serialization.Serializable

@Serializable
data object GoalsRoute

fun NavController.navigateToGoals(navOptions: NavOptions? = null) = navigate(GoalsRoute, navOptions)

fun NavGraphBuilder.goalsScreen() {
    composable<GoalsRoute> { GoalsScreen() }
}
