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
import androidx.compose.ui.res.stringResource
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
        OnboardingStep.USAGE_ACCESS -> OnboardingContent(
            uiState = uiState,
            onGrantClick = { context.openUsageAccessSettings() },
            onSkipClick = viewModel::onSkipUsageAccess,
        )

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
                stringResource(R.string.onboarding_hc_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Point(
                Icons.Outlined.Favorite,
                stringResource(R.string.onboarding_hc_point_read),
            )
            Point(
                Icons.Outlined.Lock,
                stringResource(R.string.onboarding_hc_point_privacy),
            )
            Button(onClick = onConnect, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.onboarding_hc_connect))
            }
            TextButton(onClick = onNotNow, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.onboarding_hc_not_now))
            }
            Text(
                stringResource(R.string.onboarding_hc_later),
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
        Text(stringResource(R.string.onboarding_privacy_policy))
    }
}

@Composable
internal fun OnboardingContent(
    uiState: OnboardingUiState,
    onGrantClick: () -> Unit,
    onSkipClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
                stringResource(R.string.onboarding_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Point(Icons.Outlined.Timer, stringResource(R.string.onboarding_point_screen_time))
            Point(
                Icons.Outlined.PhoneAndroid,
                stringResource(R.string.onboarding_point_access),
            )
            Point(
                Icons.Outlined.Lock,
                stringResource(R.string.onboarding_point_privacy),
            )
            Button(
                onClick = onGrantClick,
                enabled = !uiState.hasUsageAccess,
                modifier = Modifier.fillMaxWidth(),
            ) {
                val label = if (uiState.hasUsageAccess) {
                    R.string.onboarding_access_granted
                } else {
                    R.string.onboarding_allow_access
                }
                Text(stringResource(label))
            }
            TextButton(
                onClick = onSkipClick,
                enabled = !uiState.hasUsageAccess,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.onboarding_not_now))
            }
            Text(
                stringResource(R.string.onboarding_access_hint),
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
    TaskmoniumTheme { OnboardingContent(uiState = OnboardingUiState(), onGrantClick = {}, onSkipClick = {}) }
}
