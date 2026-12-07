package com.vkoukoutsas.taskmonium.core.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController

/**
 * FIT-02: the Health Connect permission dialog. UI-only access to the Health Connect client, like opening Settings
 * for usage access (ARCHITECTURE rule 4): data is read only through `core:healthconnect`. [onResult] gets the
 * permissions granted after the dialog.
 */
@Composable
fun rememberHealthConnectPermissionRequest(onResult: (Set<String>) -> Unit): (Set<String>) -> Unit {
    val launcher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        onResult(it)
    }
    return { permissions ->
        try {
            launcher.launch(permissions)
        } catch (_: ActivityNotFoundException) {
            onResult(emptySet()) // no Health Connect to ask: the screen shows its state
        }
    }
}

/** Health Connect's own settings: data sources, app priority, per-app permissions. */
fun openHealthConnectSettings(context: Context) {
    context.startSafely(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
}

/** Android 12–13: install or update Health Connect from the store. */
fun openHealthConnectInStore(context: Context) {
    context.startSafely(
        Intent(Intent.ACTION_VIEW, STORE_URI.toUri()).setPackage("com.android.vending"),
    ) || context.startSafely(Intent(Intent.ACTION_VIEW, STORE_URI.toUri()))
}

/** Opens another app's launcher activity ("Open in Fit"); false when it has none. */
fun openApp(context: Context, packageName: String): Boolean =
    context.packageManager.getLaunchIntentForPackage(packageName)?.let { context.startSafely(it) } ?: false

private fun Context.startSafely(intent: Intent): Boolean = try {
    startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
}

private const val STORE_URI =
    "market://details?id=com.google.android.apps.healthdata&url=healthconnect%3A%2F%2Fonboarding"

/** FIT-10: the two views of the Screen time tab, "Apps | Categories". */
@Composable
fun ScreenTimeViewSwitch(
    showingCategories: Boolean,
    onApps: () -> Unit,
    onCategories: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SingleChoiceSegmentedButtonRow(modifier) {
        SegmentedButton(
            selected = !showingCategories,
            onClick = { if (showingCategories) onApps() },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            label = { Text(stringResource(R.string.ui_view_apps)) },
        )
        SegmentedButton(
            selected = showingCategories,
            onClick = { if (!showingCategories) onCategories() },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            label = { Text(stringResource(R.string.ui_view_categories)) },
        )
    }
}
