package com.vkoukoutsas.taskmonium.feature.categories

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.CategoryUsage
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.ui.CategoryBreakdownBar
import com.vkoukoutsas.taskmonium.core.ui.CategoryDot
import com.vkoukoutsas.taskmonium.core.ui.CategoryEditDialog
import com.vkoukoutsas.taskmonium.core.ui.PeriodNavigator
import com.vkoukoutsas.taskmonium.core.ui.PeriodPickerDialog
import com.vkoukoutsas.taskmonium.core.ui.PeriodSelector
import com.vkoukoutsas.taskmonium.core.ui.ScreenTimeViewSwitch
import com.vkoukoutsas.taskmonium.core.ui.breakdownSegments
import com.vkoukoutsas.taskmonium.core.ui.formatDurationForAccessibility
import com.vkoukoutsas.taskmonium.core.ui.formatDurationText
import java.time.LocalDate
import kotlin.math.roundToInt

/** [UNCATEGORIZED_ID] opens the Uncategorized group. */
@Composable
internal fun CategoriesScreen(
    onCategoryClick: (categoryId: Long, kind: PeriodKind, anchor: LocalDate) -> Unit,
    onShowApps: () -> Unit = {},
    onGrantAccessClick: () -> Unit = {},
    viewModel: CategoriesViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.onEvent(CategoriesEvent.Resumed)
        onPauseOrDispose { }
    }
    CategoriesContent(
        uiState,
        viewModel::onEvent,
        onCategoryClick,
        onShowApps = onShowApps,
        onGrantAccessClick = onGrantAccessClick,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CategoriesContent(
    uiState: CategoriesUiState,
    onEvent: (CategoriesEvent) -> Unit,
    onCategoryClick: (Long, PeriodKind, LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    onShowApps: () -> Unit = {},
    onGrantAccessClick: () -> Unit = {},
) {
    var showPicker by rememberSaveable { mutableStateOf(false) }
    var showCreate by rememberSaveable { mutableStateOf(false) }
    // UX-33: the app bar scrolls away with the content and comes back on the first scroll up.
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            Column {
                TopAppBar(title = { Text(stringResource(R.string.categories_title)) }, scrollBehavior = scrollBehavior)
                // FIT-10: Categories live inside the Screen time tab.
                ScreenTimeViewSwitch(
                    showingCategories = true,
                    onApps = onShowApps,
                    onCategories = {},
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        },
        floatingActionButton = {
            if (uiState is CategoriesUiState.Success) {
                ExtendedFloatingActionButton(
                    onClick = { showCreate = true },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.categories_new)) },
                )
            }
        },
    ) { padding ->
        when (uiState) {
            CategoriesUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                CircularProgressIndicator()
            }

            // REV-24: the same state as the Apps view.
            CategoriesUiState.NoUsageAccess -> EmptyState(
                icon = Icons.Outlined.Lock,
                title = stringResource(R.string.categories_no_access_title),
                body = stringResource(R.string.categories_no_access_body),
                actionLabel = stringResource(R.string.categories_allow_access),
                onAction = onGrantAccessClick,
                modifier = Modifier.padding(padding),
            )

            is CategoriesUiState.Success -> {
                val refreshLabel = stringResource(R.string.categories_refresh)
                PullToRefreshBox(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = { onEvent(CategoriesEvent.Refresh) },
                    modifier = Modifier.padding(padding).semantics {
                        customActions = listOf(
                            CustomAccessibilityAction(refreshLabel) {
                                onEvent(CategoriesEvent.Refresh)
                                true
                            },
                        )
                    },
                ) {
                    CategoryList(
                        state = uiState,
                        onEvent = onEvent,
                        onCategoryClick = { id ->
                            onCategoryClick(id, uiState.period.kind, uiState.period.anchor(uiState.today))
                        },
                        onPickPeriod = { showPicker = true },
                    )
                }
                if (showPicker) {
                    PeriodPickerDialog(
                        period = uiState.period,
                        today = uiState.today,
                        firstRecordedDay = uiState.firstRecordedDay,
                        onSelect = {
                            onEvent(CategoriesEvent.SelectPeriod(it))
                            showPicker = false
                        },
                        onDismiss = { showPicker = false },
                    )
                }
                if (showCreate) {
                    CategoryEditDialog(
                        initial = null,
                        takenNames = uiState.categories.mapTo(HashSet()) { it.name },
                        onSave = { name, color ->
                            onEvent(CategoriesEvent.Create(name, color))
                            showCreate = false
                        },
                        onDismiss = { showCreate = false },
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryList(
    state: CategoriesUiState.Success,
    onEvent: (CategoriesEvent) -> Unit,
    onCategoryClick: (Long) -> Unit,
    onPickPeriod: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val total = state.totalMillis
    LazyColumn(modifier.fillMaxSize()) {
        item {
            PeriodSelector(
                selected = state.period.kind,
                onSelect = { onEvent(CategoriesEvent.SelectKind(it)) },
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (state.devices.isShown) {
            item { DeviceFilterRow(state.devices, onSelect = { onEvent(CategoriesEvent.SelectDevices(it)) }) }
        }
        item {
            PeriodNavigator(
                period = state.period,
                today = state.today,
                canGoBack = state.canGoBack,
                canGoForward = state.canGoForward,
                onPrevious = { onEvent(CategoriesEvent.Previous) },
                onNext = { onEvent(CategoriesEvent.Next) },
                onNow = { onEvent(CategoriesEvent.GoToNow) },
                onTitleClick = onPickPeriod,
            )
        }
        item {
            Text(
                formatDurationText(
                    total,
                    suffix = if (state.isCurrent) stringResource(R.string.categories_so_far) else "",
                ),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        item {
            // DES-05 / CAT-04: shares at a glance; the rows below give the exact times.
            CategoryBreakdownBar(
                breakdownSegments(LocalResources.current, state.groups),
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        items(state.groups, key = { it.category?.id ?: UNCATEGORIZED_ID }) { group ->
            val id = group.category?.id ?: UNCATEGORIZED_ID
            CategoryRow(group, total, Modifier.animateItem(), onClick = { onCategoryClick(id) })
        }
        item {
            // CAT-06 / ADR-0013: regrouping an app changes past totals too.
            Text(
                stringResource(R.string.categories_footnote),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            )
        }
    }
}

@Composable
private fun CategoryRow(group: CategoryUsage, total: Long, modifier: Modifier, onClick: () -> Unit) {
    val name = group.category?.name ?: stringResource(R.string.categories_uncategorized)
    val fraction = if (total > 0) group.foregroundMillis.toFloat() / total else 0f
    val percent = (fraction * 100).roundToInt()
    val apps = pluralStringResource(R.plurals.categories_apps, group.apps.size, group.apps.size)
    val description = stringResource(
        R.string.categories_row_description,
        name,
        formatDurationForAccessibility(LocalResources.current, group.foregroundMillis),
        percent,
        apps,
    )
    val color = group.category?.colorArgb
    ListItem(
        modifier = modifier
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
            },
        leadingContent = { CategoryDot(color, size = 16.dp) },
        content = { Text(name) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("$apps · $percent %")
                LinearProgressIndicator(
                    progress = { fraction },
                    color = color?.let { Color(it.toInt()) } ?: MaterialTheme.colorScheme.outline,
                    drawStopIndicator = {},
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        trailingContent = { Text(formatDurationText(group.foregroundMillis)) },
    )
}

/** DATA-10: This phone · All devices · each imported phone; the filter is shared with the Apps view. */
@Composable
private fun DeviceFilterRow(choice: CategoryDeviceChoice, onSelect: (DeviceFilter) -> Unit) {
    val options = listOf(
        DeviceFilter.ThisPhone to stringResource(R.string.categories_this_phone),
        DeviceFilter.AllDevices to stringResource(R.string.categories_all_devices),
    ) + choice.others.map { DeviceFilter.Device(it.id) to it.label.ifBlank { it.id } }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (filter, label) ->
            FilterChip(selected = choice.filter == filter, onClick = { onSelect(filter) }, label = { Text(label) })
        }
    }
}

/** Route value for the Uncategorized group (category ids start at 1). */
internal const val UNCATEGORIZED_ID = -1L

@Preview
@Composable
private fun CategoriesPreview() {
    val today = LocalDate.of(2026, 11, 30)
    val social = Category(1, "Social", 0xFF1E88E5)
    val learning = Category(2, "German learning", 0xFF43A047)
    fun usage(pkg: String, minutes: Long, category: Long?) =
        AppUsage(TrackedApp(pkg, pkg, categoryId = category), minutes * 60_000, 3, 0)
    TaskmoniumTheme {
        CategoriesContent(
            uiState = CategoriesUiState.Success(
                period = UsagePeriod.Day(today),
                today = today,
                canGoBack = true,
                canGoForward = false,
                firstRecordedDay = today.minusDays(5),
                groups = listOf(
                    CategoryUsage(social, 95 * 60_000, listOf(usage("Instagram", 95, 1))),
                    CategoryUsage(learning, 25 * 60_000, listOf(usage("Duolingo", 25, 2))),
                    CategoryUsage(null, 40 * 60_000, listOf(usage("Browser", 40, null))),
                ),
            ),
            onEvent = {},
            onCategoryClick = { _, _, _ -> },
        )
    }
}
