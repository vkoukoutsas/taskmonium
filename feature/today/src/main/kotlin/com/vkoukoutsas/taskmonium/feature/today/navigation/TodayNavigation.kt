package com.vkoukoutsas.taskmonium.feature.today.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptions
import androidx.navigation.compose.composable
import com.vkoukoutsas.taskmonium.feature.today.TodayScreen
import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable
data object TodayRoute

fun NavController.navigateToToday(navOptions: NavOptions? = null) = navigate(TodayRoute, navOptions)

fun NavGraphBuilder.todayScreen(
    onAppClick: (packageName: String, date: LocalDate) -> Unit,
    onGrantAccessClick: () -> Unit,
) {
    composable<TodayRoute> {
        TodayScreen(onAppClick = onAppClick, onGrantAccessClick = onGrantAccessClick)
    }
}
