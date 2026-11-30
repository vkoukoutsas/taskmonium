package com.vkoukoutsas.taskmonium

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.ThemeMode
import com.vkoukoutsas.taskmonium.ui.TaskmoniumApp
import dagger.hilt.android.AndroidEntryPoint

/**
 * The one and only Activity. It hosts the Compose UI tree; navigation between screens happens inside Compose
 * (see navigation/AppNavHost.kt), not between Activities.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainActivityViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Keep the system splash until we know whether to show onboarding (one DataStore read, a few ms).
        splash.setKeepOnScreenCondition { viewModel.uiState.value is MainActivityUiState.Loading }

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val ready = uiState as? MainActivityUiState.Ready
            if (ready != null) {
                val prefs = ready.preferences
                val darkTheme = when (prefs.themeMode) {
                    ThemeMode.LIGHT -> false
                    ThemeMode.DARK -> true
                    ThemeMode.SYSTEM -> isSystemInDarkTheme()
                }
                // Start destination is decided ONCE; later preference changes (theme) must not reset navigation.
                val showOnboarding = remember { ready.showOnboarding }
                TaskmoniumTheme(darkTheme = darkTheme, dynamicColor = prefs.useDynamicColor) {
                    TaskmoniumApp(startWithOnboarding = showOnboarding)
                }
            }
        }
    }
}
