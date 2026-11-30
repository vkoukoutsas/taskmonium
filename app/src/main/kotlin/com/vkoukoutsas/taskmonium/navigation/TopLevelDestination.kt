package com.vkoukoutsas.taskmonium.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.ui.graphics.vector.ImageVector
import com.vkoukoutsas.taskmonium.R
import com.vkoukoutsas.taskmonium.feature.categories.navigation.CategoriesRoute
import com.vkoukoutsas.taskmonium.feature.goals.navigation.GoalsRoute
import com.vkoukoutsas.taskmonium.feature.settings.navigation.SettingsRoute
import com.vkoukoutsas.taskmonium.feature.today.navigation.TodayRoute
import kotlin.reflect.KClass

/**
 * Tabs shown in the bottom bar / navigation rail.
 * Adding a new top-level section = add an entry here + a `xxxScreen()` call in AppNavHost.
 */
enum class TopLevelDestination(
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val route: Any,
    val routeClass: KClass<*>,
) {
    TODAY(R.string.tab_today, Icons.Filled.Timer, Icons.Outlined.Timer, TodayRoute, TodayRoute::class),
    CATEGORIES(
        R.string.tab_categories,
        Icons.Filled.Category,
        Icons.Outlined.Category,
        CategoriesRoute,
        CategoriesRoute::class,
    ),
    GOALS(R.string.tab_goals, Icons.Filled.Flag, Icons.Outlined.Flag, GoalsRoute, GoalsRoute::class),
    SETTINGS(
        R.string.tab_settings,
        Icons.Filled.Settings,
        Icons.Outlined.Settings,
        SettingsRoute,
        SettingsRoute::class,
    ),
    // Later: TRENDS (week/month view, TRK-10)
}
