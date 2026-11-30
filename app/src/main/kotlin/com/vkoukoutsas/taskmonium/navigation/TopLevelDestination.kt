package com.vkoukoutsas.taskmonium.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.ui.graphics.vector.ImageVector
import com.vkoukoutsas.taskmonium.R
import com.vkoukoutsas.taskmonium.feature.categories.navigation.CategoriesRoute
import com.vkoukoutsas.taskmonium.feature.fitness.navigation.FitnessRoute
import com.vkoukoutsas.taskmonium.feature.goals.navigation.GoalsRoute
import com.vkoukoutsas.taskmonium.feature.settings.navigation.SettingsRoute
import com.vkoukoutsas.taskmonium.feature.today.navigation.TodayRoute
import kotlin.reflect.KClass

/**
 * Tabs shown in the bottom bar / navigation rail (FIT-10, option A): Screen time · Fitness · Goals · Settings.
 * Screen time covers two routes: the app list (Today) and Categories ("Apps | Categories" inside the tab).
 * Adding a new top-level section = add an entry here + a `xxxScreen()` call in AppNavHost.
 */
enum class TopLevelDestination(
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val route: Any,
    /** Routes that select this tab; the first is [route]'s class. */
    val routeClasses: List<KClass<*>>,
) {
    SCREEN_TIME(
        R.string.tab_screen_time,
        Icons.Filled.Timer,
        Icons.Outlined.Timer,
        TodayRoute,
        listOf(TodayRoute::class, CategoriesRoute::class),
    ),
    FITNESS(
        R.string.tab_fitness,
        Icons.AutoMirrored.Filled.DirectionsWalk,
        Icons.AutoMirrored.Outlined.DirectionsWalk,
        FitnessRoute,
        listOf(FitnessRoute::class),
    ),
    GOALS(R.string.tab_goals, Icons.Filled.Flag, Icons.Outlined.Flag, GoalsRoute(), listOf(GoalsRoute::class)),
    SETTINGS(
        R.string.tab_settings,
        Icons.Filled.Settings,
        Icons.Outlined.Settings,
        SettingsRoute,
        listOf(SettingsRoute::class),
    ),
    ;

    companion object {
        /** The tabs shown: Fitness only while "Show fitness" is on. */
        fun visible(fitnessEnabled: Boolean): List<TopLevelDestination> =
            entries.filter { fitnessEnabled || it != FITNESS }
    }
}
