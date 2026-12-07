package com.vkoukoutsas.taskmonium.feature.categories

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vkoukoutsas.taskmonium.core.data.repository.AppRepository
import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.PeriodSelection
import com.vkoukoutsas.taskmonium.core.domain.distinctByDate
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject

sealed interface CategoryDetailUiState {
    data object Loading : CategoryDetailUiState

    /** The category no longer exists (deleted here or elsewhere): the screen closes. */
    data object Deleted : CategoryDetailUiState

    data class Success(
        /** null = Uncategorized. */
        val category: Category?,
        val period: UsagePeriod,
        val today: LocalDate,
        /** Apps in the group with their time in [period], most used first. A category lists unused members too. */
        val members: List<AppUsage>,
        /** Apps that can be added (not hidden, not already in the category), by name. Empty for Uncategorized. */
        val candidates: List<AppCandidate>,
        val categories: List<Category>,
        /** Rules targeting this category: listed when deleting it (CAT-07). */
        val rules: List<UsageRule> = emptyList(),
    ) : CategoryDetailUiState {
        val totalMillis: Long get() = members.sumOf { it.foregroundMillis }
    }
}

/** An app offered in "Add apps", with the category it would leave. */
data class AppCandidate(val app: TrackedApp, val currentCategory: Category?)

sealed interface CategoryDetailEvent {
    data class Edit(val name: String, val colorArgb: Long) : CategoryDetailEvent

    /** CAT-07: [deleteRules] = false disables the category's rules as retargetable drafts. */
    data class Delete(val deleteRules: Boolean = false) : CategoryDetailEvent

    /** CAT-03 bulk assignment. */
    data class AddApps(val packageNames: Set<String>) : CategoryDetailEvent
    data class Remove(val app: TrackedApp) : CategoryDetailEvent

    /** Puts apps back in the categories they had before the last change (snackbar Undo). */
    data class Undo(val previous: Map<String, Long?>) : CategoryDetailEvent
}

/** A snackbar after moving apps; the screen words it in the user's language (I18N-01). */
data class CategoryDetailMessage(val change: Change, val undo: CategoryDetailEvent.Undo) {
    sealed interface Change {
        data class Removed(val appLabel: String, val categoryName: String) : Change

        data class Added(val count: Int, val categoryName: String) : Change
    }
}

/** CAT-01 drill-down, CAT-03 bulk assignment, CAT-05 edit and delete. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CategoryDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val usageRepository: UsageRepository,
    private val appRepository: AppRepository,
    private val categoryRepository: CategoryRepository,
    ruleRepository: UsageRuleRepository,
    userDataRepository: UserDataRepository,
    observeClock: ObserveClockUseCase,
) : ViewModel() {

    // Read from SavedStateHandle by name (CategoryDetailRoute's properties), like App detail.
    private val categoryId: Long? = checkNotNull(savedStateHandle.get<Long>(KEY_CATEGORY)).takeIf { it > 0 }
    private val selection = PeriodSelection.decode(savedStateHandle[KEY_PERIOD]) ?: PeriodSelection(PeriodKind.DAY)

    private val _messages = Channel<CategoryDetailMessage>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private val category: Flow<Category?> = categoryId?.let(categoryRepository::observeCategory) ?: flowOf(null)
    private val rules: Flow<List<UsageRule>> =
        categoryId?.let(ruleRepository::observeRulesForCategory) ?: flowOf(emptyList())

    val uiState: StateFlow<CategoryDetailUiState> = combine(
        userDataRepository.userPreferences,
        observeClock(),
    ) { prefs, snapshot ->
        selection.resolve(snapshot.today, prefs.weekStart.weekFields(Locale.getDefault())) to snapshot
    }.distinctByDate().flatMapLatest { (period, snapshot) ->
        combine(
            category,
            categoryRepository.observeCategories(),
            appRepository.observeApps(),
            usageRepository.observeAppUsageInRange(period.range(snapshot.nowMillis, snapshot.zone)),
            rules,
        ) { current, categories, apps, usage, categoryRules ->
            if (categoryId != null && current == null) {
                CategoryDetailUiState.Deleted
            } else {
                state(current, period, snapshot.today, categories, apps, usage).copy(rules = categoryRules)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoryDetailUiState.Loading)

    private fun state(
        current: Category?,
        period: UsagePeriod,
        today: LocalDate,
        categories: List<Category>,
        apps: List<TrackedApp>,
        usage: List<AppUsage>,
    ): CategoryDetailUiState.Success {
        val known = categories.associateBy { it.id }
        val members = if (current == null) {
            usage.filter { it.app.categoryId?.let(known::get) == null }
        } else {
            val byPackage = usage.associateBy { it.app.packageName }
            apps.filter { it.categoryId == current.id && !it.isExcluded }
                .map { app ->
                    byPackage[app.packageName]?.copy(app = app)
                        ?: AppUsage(app, foregroundMillis = 0, sessionCount = 0, lastUsedAtMillis = 0)
                }
                .sortedWith(compareByDescending<AppUsage> { it.foregroundMillis }.thenBy { it.app.label.lowercase() })
        }
        val candidates = if (current == null) {
            emptyList()
        } else {
            apps.filter { !it.isExcluded && it.categoryId != current.id }
                .sortedBy { it.label.lowercase() }
                .map { AppCandidate(it, it.categoryId?.let(known::get)) }
        }
        return CategoryDetailUiState.Success(current, period, today, members, candidates, categories)
    }

    fun onEvent(event: CategoryDetailEvent) {
        val shown = uiState.value as? CategoryDetailUiState.Success
        when (event) {
            is CategoryDetailEvent.Edit -> shown?.category?.let { category ->
                viewModelScope.launch {
                    categoryRepository.saveCategory(category.copy(name = event.name, colorArgb = event.colorArgb))
                }
            }

            is CategoryDetailEvent.Delete -> categoryId?.let { id ->
                viewModelScope.launch { categoryRepository.deleteCategory(id, event.deleteRules) }
            }

            is CategoryDetailEvent.AddApps -> shown?.let { add(it, event.packageNames) }

            is CategoryDetailEvent.Remove -> shown?.category?.let { from ->
                val previous = mapOf(event.app.packageName to event.app.categoryId)
                move(previous.keys, null, previous, CategoryDetailMessage.Change.Removed(event.app.label, from.name))
            }

            is CategoryDetailEvent.Undo -> viewModelScope.launch {
                event.previous.entries.groupBy({ it.value }, { it.key }).forEach { (id, packages) ->
                    appRepository.setCategory(packages, id)
                }
            }
        }
    }

    private fun add(shown: CategoryDetailUiState.Success, packageNames: Set<String>) {
        val target = shown.category ?: return
        val previous = shown.candidates
            .filter { it.app.packageName in packageNames }
            .associate { it.app.packageName to it.app.categoryId }
        if (previous.isEmpty()) return
        move(previous.keys, target.id, previous, CategoryDetailMessage.Change.Added(previous.size, target.name))
    }

    private fun move(
        packages: Set<String>,
        to: Long?,
        previous: Map<String, Long?>,
        change: CategoryDetailMessage.Change,
    ) {
        viewModelScope.launch {
            appRepository.setCategory(packages, to)
            _messages.send(CategoryDetailMessage(change, CategoryDetailEvent.Undo(previous)))
        }
    }

    private companion object {
        const val KEY_CATEGORY = "categoryId"
        const val KEY_PERIOD = "period"
    }
}
