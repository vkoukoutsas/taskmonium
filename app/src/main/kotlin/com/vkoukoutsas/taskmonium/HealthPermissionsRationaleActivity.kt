package com.vkoukoutsas.taskmonium

import android.content.res.Resources
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.model.HealthDataGroup
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.UserPreferences
import com.vkoukoutsas.taskmonium.core.ui.healthGroupsText
import com.vkoukoutsas.taskmonium.core.ui.openPrivacyPolicy
import com.vkoukoutsas.taskmonium.core.ui.sendFeedback
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * FIT-02: the privacy explanation Health Connect shows from its permission dialog ("Read privacy policy") and from
 * its app settings. Health Connect only opens the permission dialog for apps that declare this screen
 * (ACTION_SHOW_PERMISSIONS_RATIONALE and the VIEW_PERMISSION_USAGE alias in the manifest).
 */
@AndroidEntryPoint
class HealthPermissionsRationaleActivity : ComponentActivity() {
    @Inject lateinit var fitnessRepository: FitnessRepository

    @Inject lateinit var userDataRepository: UserDataRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // HCD-12: exactly the types this build declares (H6: release = the shipped features' types only).
        val text = rationaleText(resources, fitnessRepository.declaredTypes(), fitnessRepository.routesDeclared())
        setContent {
            val prefs by userDataRepository.userPreferences
                .collectAsStateWithLifecycle(initialValue = UserPreferences())
            TaskmoniumThemedContent(themeMode = prefs.themeMode, useDynamicColor = prefs.useDynamicColor) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(stringResource(R.string.rationale_title), style = MaterialTheme.typography.headlineSmall)
                        text.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
                        // PROD-04: Health Connect requires a link to the full policy from this screen.
                        OutlinedButton(onClick = { openPrivacyPolicy() }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.rationale_policy))
                        }
                        TextButton(
                            onClick = { sendFeedback(BuildConfig.VERSION_NAME) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.rationale_feedback)) }
                        Button(onClick = ::finish, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.rationale_close))
                        }
                    }
                }
            }
        }
    }
}

/** HCD-12: the rationale for [declared] types, grouped (Activity, Body, Vitals, Sleep, Nutrition, Cycle…). */
internal fun rationaleText(res: Resources, declared: Set<HealthDataType>, routes: Boolean): List<String> = buildList {
    add(res.getString(R.string.rationale_intro))
    addAll(healthGroupsText(res, declared).map { res.getString(R.string.rationale_bullet, it) })
    if (declared.any { it.group == HealthDataGroup.CYCLE }) add(res.getString(R.string.rationale_cycle))
    if (routes) add(res.getString(R.string.rationale_routes))
    PRIVACY.forEach { add(res.getString(it)) }
}

private val PRIVACY = listOf(
    R.string.rationale_read_only,
    R.string.rationale_on_device,
    R.string.rationale_history,
    R.string.rationale_disconnect,
)
