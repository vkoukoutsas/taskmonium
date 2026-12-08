package com.vkoukoutsas.taskmonium.feature.today.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptions
import androidx.navigation.compose.composable
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.feature.today.TodayScreen
import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable
data object TodayRoute

fun NavController.navigateToToday(navOptions: NavOptions? = null) = navigate(TodayRoute, navOptions)

/** [onAppClick] passes the shown period (kind + a day inside it) so App detail opens on the same range (RANGE-08). */
fun NavGraphBuilder.todayScreen(
    onAppClick: (packageName: String, kind: PeriodKind, anchor: LocalDate) -> Unit,
    onGrantAccessClick: () -> Unit,
    onShowCategories: () -> Unit = {},
    onOpenFitness: () -> Unit = {},
    onOpenGoals: () -> Unit = {},
    onCategoryClick: ((categoryId: Long, kind: PeriodKind, anchor: LocalDate) -> Unit)? = null,
) {
    composable<TodayRoute> {
        TodayScreen(
            onAppClick = onAppClick,
            onGrantAccessClick = onGrantAccessClick,
            onShowCategories = onShowCategories,
            onOpenFitness = onOpenFitness,
            onOpenGoals = onOpenGoals,
            onCategoryClick = onCategoryClick,
        )
    }
}
