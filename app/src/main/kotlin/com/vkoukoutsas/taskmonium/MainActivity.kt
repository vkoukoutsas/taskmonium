package com.vkoukoutsas.taskmonium

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.common.message.AppMessageAction
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.ThemeMode
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.work.notifications.AchievementNotifier
import com.vkoukoutsas.taskmonium.core.work.notifications.RuleNotifier
import com.vkoukoutsas.taskmonium.ui.TaskmoniumApp
import dagger.hilt.android.AndroidEntryPoint

/**
 * The one and only Activity. It hosts the Compose UI tree; navigation between screens happens inside Compose
 * (see navigation/AppNavHost.kt), not between Activities.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainActivityViewModel by viewModels()

    /** FIT-13: a notification tap asks to open the Goals tab on its area (screen time or fitness). */
    private var openGoals by mutableStateOf<TrackingDomain?>(null)

    /** ACH-04: an achievement notification asks to open the Achievements page. */
    private var openAchievements by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            openGoals = intent.goalsDomain()
            openAchievements = intent.opensAchievements()
        }

        // Keep the system splash until we know whether to show onboarding (one DataStore read, a few ms).
        splash.setKeepOnScreenCondition { viewModel.uiState.value is MainActivityUiState.Loading }

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val ready = uiState as? MainActivityUiState.Ready
            if (ready != null) {
                val prefs = ready.preferences
                // Start destination is decided ONCE; later preference changes (theme, onboarding) must not reset
                // navigation, while showOnboarding stays live so deep links work immediately after onboarding ends.
                val startWithOnboarding = rememberSaveable { ready.showOnboarding }
                TaskmoniumThemedContent(
                    themeMode = prefs.themeMode,
                    useDynamicColor = prefs.useDynamicColor,
                ) {
                    TaskmoniumApp(
                        startWithOnboarding = startWithOnboarding,
                        showOnboarding = ready.showOnboarding,
                        fitnessEnabled = prefs.fitnessEnabled,
                        openGoals = openGoals,
                        onGoalsOpened = { openGoals = null },
                        openAchievements = openAchievements,
                        onAchievementsOpened = { openAchievements = false },
                        messages = viewModel.messages,
                        onMessageAction = ::onMessageAction,
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onResume()
    }

    private fun onMessageAction(action: AppMessageAction) = when (action) {
        AppMessageAction.OPEN_USAGE_ACCESS -> startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.goalsDomain()?.let { openGoals = it }
        if (intent.opensAchievements()) openAchievements = true
    }

    private fun Intent.opensAchievements(): Boolean =
        getBooleanExtra(AchievementNotifier.EXTRA_OPEN_ACHIEVEMENTS, false)

    private fun Intent.goalsDomain(): TrackingDomain? = getStringExtra(RuleNotifier.EXTRA_OPEN_GOALS)?.let { name ->
        TrackingDomain.entries.firstOrNull {
            it.name ==
                name
        }
    }
}

internal fun resolveDarkTheme(themeMode: ThemeMode, systemDarkTheme: Boolean): Boolean = when (themeMode) {
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
    ThemeMode.SYSTEM -> systemDarkTheme
}

/**
 * Applies [TaskmoniumTheme] and keeps status/navigation bar icon contrast aligned with the active [themeMode],
 * even when the in-app theme overrides the OS dark-mode setting (REV-22).
 */
@Composable
internal fun ComponentActivity.TaskmoniumThemedContent(
    themeMode: ThemeMode,
    useDynamicColor: Boolean,
    content: @Composable () -> Unit,
) {
    val darkTheme = resolveDarkTheme(themeMode, isSystemInDarkTheme())
    DisposableEffect(darkTheme) {
        val barStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { darkTheme }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
        onDispose {}
    }
    TaskmoniumTheme(darkTheme = darkTheme, dynamicColor = useDynamicColor, content = content)
}
