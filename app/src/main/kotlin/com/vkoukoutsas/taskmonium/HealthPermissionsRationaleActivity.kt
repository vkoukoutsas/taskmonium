package com.vkoukoutsas.taskmonium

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.HealthDataGroup
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // HCD-12: exactly the types this build declares (H6: release = the shipped features' types only).
        val text = rationaleText(fitnessRepository.declaredTypes(), fitnessRepository.routesDeclared())
        setContent {
            TaskmoniumTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text("How Taskmonium uses Health Connect", style = MaterialTheme.typography.headlineSmall)
                        text.forEach { Text(it, style = MaterialTheme.typography.bodyLarge) }
                        // PROD-04: Health Connect requires a link to the full policy from this screen.
                        OutlinedButton(onClick = { openPrivacyPolicy() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Read the full privacy policy")
                        }
                        TextButton(
                            onClick = { sendFeedback(BuildConfig.VERSION_NAME) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Questions? Send feedback") }
                        Button(onClick = ::finish, modifier = Modifier.fillMaxWidth()) { Text("Close") }
                    }
                }
            }
        }
    }
}

/** HCD-12: the rationale for [declared] types, grouped (Activity, Body, Vitals, Sleep, Nutrition, Cycle…). */
internal fun rationaleText(declared: Set<HealthDataType>, routes: Boolean): List<String> = buildList {
    add(
        "Taskmonium reads this data from Health Connect, only the types you allow, to show it next to your screen " +
            "time and to track your goals:",
    )
    addAll(healthGroupsText(declared).map { "• $it" })
    if (declared.any { it.group == HealthDataGroup.CYCLE }) {
        add(
            "Cycle tracking and sexual activity are kept in a separate file on this phone. They are never part of " +
                "Android backup, a transfer to a new phone or a backup file you save.",
        )
    }
    if (routes) {
        add("If you allow exercise routes, each workout's route is kept with it and is part of Android backup.")
    }
    addAll(PRIVACY)
}

private val PRIVACY = listOf(
    "It only reads. It never writes, changes or deletes anything in Health Connect.",
    "The data is copied into Taskmonium's database on this phone. Taskmonium has no account, no server and " +
        "no internet permission, so nothing is sent anywhere by the app. Android may include the database in " +
        "your device backup, depending on your backup settings.",
    "“Past data” lets Taskmonium import your whole history; without it, Health Connect only allows about " +
        "30 days before you connected. “Background” lets it update every hour and send fitness reminders.",
    "You can disconnect in Taskmonium's Settings or remove access in Health Connect at any time. Data " +
        "already imported stays in the app until you remove it with Settings › Fitness › Delete fitness data.",
)
