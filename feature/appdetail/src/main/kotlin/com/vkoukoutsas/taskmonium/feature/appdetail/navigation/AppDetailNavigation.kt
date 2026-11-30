package com.vkoukoutsas.taskmonium.feature.appdetail.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.vkoukoutsas.taskmonium.feature.appdetail.AppDetailScreen
import kotlinx.serialization.Serializable
import java.time.LocalDate

/** Property names are read by AppDetailViewModel from SavedStateHandle: rename both together. */
@Serializable
data class AppDetailRoute(val packageName: String, val epochDay: Long)

fun NavController.navigateToAppDetail(packageName: String, date: LocalDate) =
    navigate(AppDetailRoute(packageName, date.toEpochDay()))

fun NavGraphBuilder.appDetailScreen(onBack: () -> Unit) {
    composable<AppDetailRoute> {
        AppDetailScreen(onBack = onBack)
    }
}
