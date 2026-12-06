package com.vkoukoutsas.taskmonium.feature.onboarding

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.ui.openPrivacyPolicy
import com.vkoukoutsas.taskmonium.core.ui.rememberHealthConnectPermissionRequest
import kotlinx.coroutines.launch

@Composable
internal fun OnboardingScreen(onDone: () -> Unit, viewModel: OnboardingViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LifecycleResumeEffect(Unit) {
        viewModel.onResume()
        onPauseOrDispose { }
    }
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                OnboardingEffect.Done -> onDone()
            }
        }
    }

    val scope = rememberCoroutineScope()
    val request = rememberHealthConnectPermissionRequest { viewModel.onHealthConnectAnswered(connect = true) }
    when (uiState.step) {
        OnboardingStep.USAGE_ACCESS ->
            OnboardingContent(uiState = uiState, onGrantClick = { context.openUsageAccessSettings() })

        OnboardingStep.HEALTH_CONNECT -> HealthConnectPage(
            onConnect = { scope.launch { request(viewModel.healthPermissionsToRequest()) } },
            onNotNow = { viewModel.onHealthConnectAnswered(connect = false) },
        )
    }
}

/** FIT-10: optional, after usage access on the first run. "Not now" leaves the Fitness tab not connected. */
@Composable
internal fun HealthConnectPage(onConnect: () -> Unit, onNotNow: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Icon(
                Icons.AutoMirrored.Outlined.DirectionsWalk,
                contentDescription = null,
                modifier = Modifier.size(64.dp).align(Alignment.CenterHorizontally),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                "Also track steps, walks and rides?",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Point(
                Icons.Outlined.Favorite,
                "Taskmonium can read your steps and your walks, hikes and bike rides from Health Connect, where your " +
                    "phone, watch and fitness apps keep them. Then you can set fitness goals too.",
            )
            Point(
                Icons.Outlined.Lock,
                "It only reads, never changes anything in Health Connect, and the data stays on this phone.",
            )
            Button(onClick = onConnect, modifier = Modifier.fillMaxWidth()) { Text("Connect") }
            TextButton(onClick = onNotNow, modifier = Modifier.fillMaxWidth()) { Text("Not now") }
            Text(
                "You can connect later from the Fitness tab or Settings.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PrivacyPolicyLink()
        }
    }
}

/** PROD-04: the full policy, before any permission is granted. Opens the browser. */
@Composable
private fun PrivacyPolicyLink() {
    val context = LocalContext.current
    TextButton(onClick = { context.openPrivacyPolicy() }, modifier = Modifier.fillMaxWidth()) {
        Text("Privacy policy")
    }
}

@Composable
internal fun OnboardingContent(uiState: OnboardingUiState, onGrantClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Icon(
                Icons.Filled.Insights,
                contentDescription = null,
                modifier = Modifier.size(64.dp).align(Alignment.CenterHorizontally),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                "See where your time goes",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Point(Icons.Outlined.Timer, "Daily screen time per app: how long, how often, and when.")
            Point(
                Icons.Outlined.PhoneAndroid,
                "Android needs you to allow \"Usage access\" for Taskmonium. " +
                    "It's a system setting; the next screen opens it.",
            )
            Point(
                Icons.Outlined.Lock,
                "Taskmonium processes your usage on this phone. It has no account, no server and no internet " +
                    "permission. Android may back up or transfer your usage history and settings, depending on " +
                    "your device's backup settings.",
            )
            Button(onClick = onGrantClick, modifier = Modifier.fillMaxWidth()) {
                Text(if (uiState.hasUsageAccess) "Access granted" else "Allow usage access")
            }
            Text(
                "In the list, find Taskmonium and turn on \"Permit usage access\", then come back.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PrivacyPolicyLink()
        }
    }
}

@Composable
private fun Point(icon: ImageVector, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * Opens Settings > Usage access. With a package: URI, Android 10+ jumps straight to OUR toggle on most devices
 * (including Pixels); otherwise the full list opens.
 */
internal fun Context.openUsageAccessSettings() {
    val direct = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, "package:$packageName".toUri())
    try {
        startActivity(direct)
    } catch (_: ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    }
}

@Preview
@Composable
private fun OnboardingPreview() {
    TaskmoniumTheme { OnboardingContent(uiState = OnboardingUiState(), onGrantClick = {}) }
}
