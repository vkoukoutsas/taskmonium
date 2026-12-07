package com.vkoukoutsas.taskmonium.feature.fitness

import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.model.ActivitySession
import com.vkoukoutsas.taskmonium.core.model.Amounts
import com.vkoukoutsas.taskmonium.core.ui.AppIcon
import com.vkoukoutsas.taskmonium.core.ui.currentLocale
import com.vkoukoutsas.taskmonium.core.ui.formatDuration
import com.vkoukoutsas.taskmonium.core.ui.openApp
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject

sealed interface ActivityDetailUiState {
    data object Loading : ActivityDetailUiState
    data object NotFound : ActivityDetailUiState
    data class Success(val session: ActivitySession, val isHidden: Boolean = false) : ActivityDetailUiState
}

/** FIT-09: one walk, hike or ride. [KEY_ID] is the Health Connect record id from the route. */
@HiltViewModel
class ActivityDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val fitnessRepository: FitnessRepository,
) : ViewModel() {
    private val id: String = savedStateHandle.get<String>(KEY_ID).orEmpty()

    val uiState: StateFlow<ActivityDetailUiState> =
        combine(fitnessRepository.observeSession(id), fitnessRepository.observeIsHidden(id)) { session, hidden ->
            session?.let { ActivityDetailUiState.Success(it, hidden) } ?: ActivityDetailUiState.NotFound
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActivityDetailUiState.Loading)

    /** FIT-19: leave the imported row alone; only Taskmonium's lists, totals and goals skip it. */
    fun setHidden(hidden: Boolean) {
        viewModelScope.launch { fitnessRepository.setHidden(id, hidden) }
    }

    internal companion object {
        const val KEY_ID = "id"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActivityDetailScreen(onBack: () -> Unit, viewModel: ActivityDetailViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val title = (uiState as? ActivityDetailUiState.Success)?.session?.let { it.title ?: activityName(it.type) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title ?: "Activity") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        when (val state = uiState) {
            ActivityDetailUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                CircularProgressIndicator()
            }

            ActivityDetailUiState.NotFound -> EmptyState(
                icon = Icons.Outlined.Delete,
                title = "Activity not found",
                body = "It isn't in the imported data.",
                modifier = Modifier.padding(padding),
            )

            is ActivityDetailUiState.Success -> SessionDetails(
                session = state.session,
                isHidden = state.isHidden,
                onSetHidden = viewModel::setHidden,
                modifier = Modifier.padding(padding),
            )
        }
    }
}

@Composable
private fun SessionDetails(
    session: ActivitySession,
    isHidden: Boolean,
    onSetHidden: (Boolean) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val locale = currentLocale()
    val appLabel = remember(session.sourcePackage) {
        try {
            val info = context.packageManager.getApplicationInfo(session.sourcePackage, 0)
            context.packageManager.getApplicationLabel(info).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            session.sourcePackage
        }
    }
    val zone = ZoneId.systemDefault()
    val start = Instant.ofEpochMilli(session.startMillis).atZone(zone)
    val end = Instant.ofEpochMilli(session.endMillis).atZone(zone)
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
    val recordedOffset = session.zoneOffsetSeconds?.let(ZoneOffset::ofTotalSeconds)
    val elsewhere = recordedOffset != null && recordedOffset != start.offset
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row("Date", start.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)))
        Row("Time", "${start.format(time)} – ${end.format(time)}")
        if (elsewhere) {
            val local = Instant.ofEpochMilli(session.startMillis).atOffset(recordedOffset)
            Row("Local time there", "${local.format(time)} (UTC$recordedOffset)")
        }
        Row("Duration", formatDuration(session.durationMillis))
        Row("Active time", formatDuration(session.activeMillis.coerceAtMost(session.durationMillis)))
        Row("Steps", session.steps?.let { Amounts.steps(it, locale) } ?: "Not recorded")
        Row("Type", activityName(session.type))
        if (session.isManual) Row("Entry", "Added manually")
        ListItem(
            leadingContent = { AppIcon(session.sourcePackage) },
            content = { Text(appLabel) },
            supportingContent = { Text("Recorded by") },
        )
        OutlinedButton(
            onClick = { openApp(context, session.sourcePackage) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        ) { Text("Open in $appLabel") }
        HiddenControl(isHidden, onSetHidden)
        Text(
            "Read from Health Connect. Taskmonium doesn't change or delete it there.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
        )
    }
}

/** FIT-19: hiding is reversible and never deletes the imported session. */
@Composable
private fun HiddenControl(isHidden: Boolean, onSetHidden: (Boolean) -> Unit) {
    if (isHidden) {
        Text(
            "Hidden. This activity doesn't count toward totals or goals.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
    TextButton(
        onClick = { onSetHidden(!isHidden) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) { Text(hiddenActionLabel(isHidden)) }
}

internal fun hiddenActionLabel(isHidden: Boolean): String =
    if (isHidden) "Show in totals and goals" else "Hide from totals and goals"

@Composable
private fun Row(label: String, value: String) {
    ListItem(content = { Text(value) }, overlineContent = { Text(label) })
}
