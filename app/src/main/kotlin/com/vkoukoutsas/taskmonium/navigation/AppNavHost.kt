package com.vkoukoutsas.taskmonium.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.navOptions
import com.vkoukoutsas.taskmonium.feature.appdetail.navigation.appDetailScreen
import com.vkoukoutsas.taskmonium.feature.appdetail.navigation.navigateToAppDetail
import com.vkoukoutsas.taskmonium.feature.categories.navigation.categoriesScreen
import com.vkoukoutsas.taskmonium.feature.categories.navigation.categoryDetailScreen
import com.vkoukoutsas.taskmonium.feature.categories.navigation.navigateToCategoryDetail
import com.vkoukoutsas.taskmonium.feature.goals.navigation.goalsScreen
import com.vkoukoutsas.taskmonium.feature.goals.navigation.navigateToRuleEditor
import com.vkoukoutsas.taskmonium.feature.goals.navigation.ruleEditorScreen
import com.vkoukoutsas.taskmonium.feature.onboarding.navigation.OnboardingRoute
import com.vkoukoutsas.taskmonium.feature.onboarding.navigation.navigateToOnboarding
import com.vkoukoutsas.taskmonium.feature.onboarding.navigation.onboardingScreen
import com.vkoukoutsas.taskmonium.feature.settings.navigation.hiddenAppsScreen
import com.vkoukoutsas.taskmonium.feature.settings.navigation.navigateToHiddenApps
import com.vkoukoutsas.taskmonium.feature.settings.navigation.settingsScreen
import com.vkoukoutsas.taskmonium.feature.today.navigation.TodayRoute
import com.vkoukoutsas.taskmonium.feature.today.navigation.navigateToToday
import com.vkoukoutsas.taskmonium.feature.today.navigation.todayScreen

/**
 * The navigation graph. Each feature module exposes:
 *   - a @Serializable Route object/class
 *   - `NavGraphBuilder.xxxScreen(...)` to register itself
 *   - `NavController.navigateToXxx(...)` to be navigated to
 * Features never reference each other; cross-feature navigation is wired HERE via lambdas.
 *
 *   Onboarding ──► Today ──► App detail
 *                  Categories | Goals | Settings   (tabs)
 *                  Categories ──► Category detail ──► App detail
 *                  Goals / App detail / Category detail ──► Rule editor
 *                                       Settings ──► Hidden apps
 */
@Composable
fun AppNavHost(navController: NavHostController, startWithOnboarding: Boolean, modifier: Modifier = Modifier) {
    NavHost(
        navController = navController,
        startDestination = if (startWithOnboarding) OnboardingRoute else TodayRoute,
        modifier = modifier,
    ) {
        onboardingScreen(
            onDone = {
                // Came from Today's "Allow usage access" -> just go back.
                // First launch -> replace onboarding with Today.
                if (!navController.popBackStack(TodayRoute, inclusive = false)) {
                    navController.navigateToToday(navOptions { popUpTo(OnboardingRoute) { inclusive = true } })
                }
            },
        )
        todayScreen(
            onAppClick = navController::navigateToAppDetail,
            onGrantAccessClick = { navController.navigateToOnboarding() },
        )
        appDetailScreen(
            onBack = navController::popBackStack,
            onAddRule = { packageName -> navController.navigateToRuleEditor(packageName = packageName) },
            onEditRule = { ruleId -> navController.navigateToRuleEditor(ruleId = ruleId) },
        )
        categoriesScreen(onCategoryClick = navController::navigateToCategoryDetail)
        categoryDetailScreen(
            onBack = navController::popBackStack,
            onAppClick = navController::navigateToAppDetail,
            onAddRule = { categoryId -> navController.navigateToRuleEditor(categoryId = categoryId) },
            onEditRule = { ruleId -> navController.navigateToRuleEditor(ruleId = ruleId) },
        )
        goalsScreen(
            onAddRule = { navController.navigateToRuleEditor() },
            onEditRule = { ruleId -> navController.navigateToRuleEditor(ruleId = ruleId) },
            onGrantAccessClick = { navController.navigateToOnboarding() },
        )
        ruleEditorScreen(onClose = navController::popBackStack)
        settingsScreen(onHiddenAppsClick = navController::navigateToHiddenApps)
        hiddenAppsScreen(onBack = navController::popBackStack)
    }
}
