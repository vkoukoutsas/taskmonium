package com.vkoukoutsas.taskmonium.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.navOptions
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.ui.EDITOR_MESSAGE_KEY
import com.vkoukoutsas.taskmonium.feature.appdetail.navigation.appDetailScreen
import com.vkoukoutsas.taskmonium.feature.appdetail.navigation.navigateToAppDetail
import com.vkoukoutsas.taskmonium.feature.categories.navigation.categoriesScreen
import com.vkoukoutsas.taskmonium.feature.categories.navigation.categoryDetailScreen
import com.vkoukoutsas.taskmonium.feature.categories.navigation.navigateToCategories
import com.vkoukoutsas.taskmonium.feature.categories.navigation.navigateToCategoryDetail
import com.vkoukoutsas.taskmonium.feature.fitness.navigation.FitnessRoute
import com.vkoukoutsas.taskmonium.feature.fitness.navigation.activityDetailScreen
import com.vkoukoutsas.taskmonium.feature.fitness.navigation.fitnessScreen
import com.vkoukoutsas.taskmonium.feature.fitness.navigation.navigateToActivityDetail
import com.vkoukoutsas.taskmonium.feature.goals.navigation.GoalsRoute
import com.vkoukoutsas.taskmonium.feature.goals.navigation.achievementsScreen
import com.vkoukoutsas.taskmonium.feature.goals.navigation.goalsScreen
import com.vkoukoutsas.taskmonium.feature.goals.navigation.navigateToAchievements
import com.vkoukoutsas.taskmonium.feature.goals.navigation.navigateToCombinedEditor
import com.vkoukoutsas.taskmonium.feature.goals.navigation.navigateToGoalGroups
import com.vkoukoutsas.taskmonium.feature.goals.navigation.navigateToRuleEditor
import com.vkoukoutsas.taskmonium.feature.goals.navigation.ruleEditorScreen
import com.vkoukoutsas.taskmonium.feature.onboarding.navigation.OnboardingRoute
import com.vkoukoutsas.taskmonium.feature.onboarding.navigation.navigateToOnboarding
import com.vkoukoutsas.taskmonium.feature.onboarding.navigation.onboardingScreen
import com.vkoukoutsas.taskmonium.feature.settings.navigation.dataBackupScreen
import com.vkoukoutsas.taskmonium.feature.settings.navigation.diagnosticsScreen
import com.vkoukoutsas.taskmonium.feature.settings.navigation.hiddenAppsScreen
import com.vkoukoutsas.taskmonium.feature.settings.navigation.navigateToDataBackup
import com.vkoukoutsas.taskmonium.feature.settings.navigation.navigateToDiagnostics
import com.vkoukoutsas.taskmonium.feature.settings.navigation.navigateToHiddenApps
import com.vkoukoutsas.taskmonium.feature.settings.navigation.navigateToNotTrackedApps
import com.vkoukoutsas.taskmonium.feature.settings.navigation.navigateToSettingsPage
import com.vkoukoutsas.taskmonium.feature.settings.navigation.notTrackedAppsScreen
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
 *   Onboarding ──► Screen time ──► App detail / Category detail / Manage categories
 *                  Fitness ──► Activity detail
 *                  Goals (Screen time | Fitness) | Settings   (tabs)
 *                  Goals / Fitness / App detail / Category detail ──► Rule editor
 *                  Goals ──► Achievements (ACH-04) / Goal groups (ACH-07)
 *                                       Settings ──► Tracking / Notifications / Fitness & Health Connect /
 *                                                    Appearance / Privacy & about ──► Licenses   (UX-19 A)
 *                                       Settings ──► Hidden apps / Data & backup / Diagnostics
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
            onCategoryClick = navController::navigateToCategoryDetail,
            onGrantAccessClick = { navController.navigateToOnboarding() },
            // TODAY-06: "Manage categories" in the Screen time tab's app bar.
            onShowCategories = {
                navController.navigateToCategories(navOptions { launchSingleTop = true })
            },
            // FIT-18: the card switches to the Fitness tab like its bottom-bar item.
            onOpenFitness = {
                navController.navigate(FitnessRoute) {
                    popUpTo(TodayRoute) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            },
            // REV-24: the goals summary card switches to the Goals tab like its bottom-bar item.
            onOpenGoals = {
                navController.navigate(GoalsRoute()) {
                    popUpTo(TodayRoute) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            },
        )
        appDetailScreen(
            onBack = navController::popBackStack,
            onAddRule = { packageName -> navController.navigateToRuleEditor(packageName = packageName) },
            onEditRule = { ruleId -> navController.navigateToRuleEditor(ruleId = ruleId) },
            onCategoryClick = navController::navigateToCategoryDetail,
        )
        categoriesScreen(
            onCategoryClick = navController::navigateToCategoryDetail,
            onBack = {
                if (!navController.popBackStack(TodayRoute, inclusive = false)) navController.navigateToToday()
            },
            onGrantAccessClick = { navController.navigateToOnboarding() },
        )
        categoryDetailScreen(
            onBack = navController::popBackStack,
            onAppClick = navController::navigateToAppDetail,
            onAddRule = { categoryId -> navController.navigateToRuleEditor(categoryId = categoryId) },
            onEditRule = { ruleId -> navController.navigateToRuleEditor(ruleId = ruleId) },
        )
        fitnessScreen(
            onActivityClick = navController::navigateToActivityDetail,
            onEditRule = { ruleId -> navController.navigateToRuleEditor(ruleId = ruleId) },
            onAddGoal = { navController.navigateToRuleEditor(domain = TrackingDomain.FITNESS) },
        )
        activityDetailScreen(onBack = navController::popBackStack)
        goalsScreen(
            onAddRule = { domain ->
                if (domain == TrackingDomain.COMBINED) {
                    navController.navigateToCombinedEditor()
                } else {
                    navController.navigateToRuleEditor(domain = domain)
                }
            },
            onEditRule = { ruleId -> navController.navigateToRuleEditor(ruleId = ruleId) },
            onEditCombined = { ruleId -> navController.navigateToCombinedEditor(ruleId) },
            onOpenAchievements = { navController.navigateToAchievements() },
            onOpenGroups = { navController.navigateToGoalGroups() },
            onGrantAccessClick = { navController.navigateToOnboarding() },
            onUseTemplate = { template -> navController.navigateToRuleEditor(template = template) },
            onOpenFitness = {
                navController.navigate(FitnessRoute) {
                    popUpTo(TodayRoute) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            },
        )
        achievementsScreen(
            onBack = navController::popBackStack,
            // REV-25: an achievement row opens its goal (the combined editor for a combined goal).
            onOpenGoal = { rule ->
                if (rule.target is RuleTarget.Combined) {
                    navController.navigateToCombinedEditor(rule.id)
                } else {
                    navController.navigateToRuleEditor(ruleId = rule.id)
                }
            },
        )
        ruleEditorScreen(
            onClose = { message ->
                // UX-31: the screen underneath shows it (EditorMessageEffect).
                message?.let { navController.previousBackStackEntry?.savedStateHandle?.set(EDITOR_MESSAGE_KEY, it) }
                navController.popBackStack()
            },
            // REV-25: the combined editor's "Add a goal" opens a personal goal; the goal list refreshes behind it.
            onAddGoal = { navController.navigateToRuleEditor(domain = TrackingDomain.CUSTOM) },
        )
        settingsScreen(
            onHiddenAppsClick = navController::navigateToHiddenApps,
            onDataBackupClick = navController::navigateToDataBackup,
            onDiagnosticsClick = navController::navigateToDiagnostics,
            onPageClick = navController::navigateToSettingsPage,
            onBack = { navController.popBackStack() },
            onNotTrackedAppsClick = navController::navigateToNotTrackedApps,
        )
        hiddenAppsScreen(onBack = navController::popBackStack)
        notTrackedAppsScreen(onBack = navController::popBackStack)
        dataBackupScreen(onBack = navController::popBackStack)
        diagnosticsScreen(onBack = navController::popBackStack)
    }
}
