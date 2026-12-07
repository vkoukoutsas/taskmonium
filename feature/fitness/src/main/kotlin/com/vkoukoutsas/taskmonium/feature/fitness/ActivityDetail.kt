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
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val session = (uiState as? ActivityDetailUiState.Success)?.session
    val title = session?.let { it.title ?: stringResource(activityNameRes(it.type)) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val res = LocalResources.current
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(title ?: stringResource(R.string.fitness_activity)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.fitness_back),
                        )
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
                title = stringResource(R.string.fitness_not_found),
                body = stringResource(R.string.fitness_not_found_body),
                modifier = Modifier.padding(padding),
            )

            is ActivityDetailUiState.Success -> SessionDetails(
                session = state.session,
                isHidden = state.isHidden,
                onSetHidden = viewModel::setHidden,
                onOpenAppFailed = { appLabel ->
                    scope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(res.getString(R.string.fitness_open_app_failed, appLabel))
                    }
                },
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
    onOpenAppFailed: (String) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val locale = currentLocale()
    val appLabel by produceState(initialValue = session.sourcePackage, session.sourcePackage, context) {
        value = withContext(Dispatchers.IO) {
            try {
                val info = context.packageManager.getApplicationInfo(session.sourcePackage, 0)
                context.packageManager.getApplicationLabel(info).toString()
            } catch (_: PackageManager.NameNotFoundException) {
                session.sourcePackage
            }
        }
    }
    val zone = ZoneId.systemDefault()
    val start = Instant.ofEpochMilli(session.startMillis).atZone(zone)
    val end = Instant.ofEpochMilli(session.endMillis).atZone(zone)
    val time = remember(locale) { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale) }
    val date = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale) }
    val recordedOffset = session.zoneOffsetSeconds?.let(ZoneOffset::ofTotalSeconds)
    val elsewhere = recordedOffset != null && recordedOffset != start.offset
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(stringResource(R.string.fitness_date), start.format(date))
        Row(stringResource(R.string.fitness_time), "${start.format(time)} – ${end.format(time)}")
        if (elsewhere) {
            val local = Instant.ofEpochMilli(session.startMillis).atOffset(recordedOffset)
            Row(stringResource(R.string.fitness_local_time), "${local.format(time)} (UTC$recordedOffset)")
        }
        Row(stringResource(R.string.fitness_duration), formatDuration(session.durationMillis))
        val active = session.activeMillis.coerceAtMost(session.durationMillis)
        Row(stringResource(R.string.fitness_active_time), formatDuration(active))
        Row(
            stringResource(R.string.fitness_steps),
            session.steps?.let { Amounts.steps(it, locale) } ?: stringResource(R.string.fitness_not_recorded),
        )
        Row(stringResource(R.string.fitness_type), stringResource(activityNameRes(session.type)))
        if (session.isManual) {
            Row(stringResource(R.string.fitness_entry), stringResource(R.string.fitness_added_manually))
        }
        ListItem(
            leadingContent = { AppIcon(session.sourcePackage) },
            content = { Text(appLabel) },
            supportingContent = { Text(stringResource(R.string.fitness_recorded_by)) },
        )
        OutlinedButton(
            onClick = {
                if (!openApp(context, session.sourcePackage)) {
                    onOpenAppFailed(appLabel)
                }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        ) { Text(stringResource(R.string.fitness_open_in, appLabel)) }
        HiddenControl(isHidden, onSetHidden)
        Text(
            stringResource(R.string.fitness_read_only),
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
            stringResource(R.string.fitness_hidden_note),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
    TextButton(
        onClick = { onSetHidden(!isHidden) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) { Text(stringResource(hiddenActionLabel(isHidden))) }
}

@Composable
private fun Row(label: String, value: String) {
    ListItem(content = { Text(value) }, overlineContent = { Text(label) })
}
