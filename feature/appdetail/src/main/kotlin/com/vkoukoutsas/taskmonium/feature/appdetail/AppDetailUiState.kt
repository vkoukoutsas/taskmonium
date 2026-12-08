package com.vkoukoutsas.taskmonium.feature.appdetail

import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.model.BucketSize
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.DefaultCategories
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.PeriodUsage
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import java.time.LocalDate

sealed interface AppDetailUiState {
    data object Loading : AppDetailUiState

    data class Success(
        val app: TrackedApp,
        val period: UsagePeriod,
        val today: LocalDate,
        val canGoBack: Boolean,
        val canGoForward: Boolean,
        /** This app's chart buckets and stats for [period]. */
        val usage: PeriodUsage,
        /** Sessions overlapping the range, oldest first; only loaded for 24 h / 48 h / Day ([showsSessions]). */
        val sessions: List<UsageSession>,
        /** All categories, for the picker (DET-03). */
        val categories: List<Category> = emptyList(),
        /** DET-05: today's rules that count this app: its own, its category's, all screen time. */
        val rules: List<RuleProgressItem> = emptyList(),
    ) : AppDetailUiState {
        /**
         * The active cap closest to being hit (least time left), highlighted; null when no cap is still open.
         * Overlapping rules are independent, so the first one to trip may be the category's, not the app's.
         */
        val nearestLimit: RuleProgressItem?
            get() = rules
                .filter { it.rule.type.isCap && it.progress.status in OPEN_CAP }
                .minByOrNull { it.progress.remaining }

        /** The app's category; null = Uncategorized (also when its category was just deleted). */
        val category: Category? get() = app.categoryId?.let { id -> categories.firstOrNull { it.id == id } }

        /** CAT-02: a one-tap category for an uncategorized app, from its declared system category; null = none. */
        val suggestedCategory: Category? get() = DefaultCategories.suggestionFor(app, categories)

        /** 24 h / 48 h / Day list single sessions; longer periods list one row per day (or month for Year). */
        val showsSessions: Boolean get() = period.bucketSize == BucketSize.HOUR
        val totalMillis: Long get() = usage.stats.totalMillis
        val longestSessionMillis: Long get() = usage.stats.longestSessionMillis
    }
}

sealed interface AppDetailEvent {
    data class SetHidden(val hidden: Boolean) : AppDetailEvent

    /** DET-03; null = Uncategorized. */
    data class SetCategory(val categoryId: Long?) : AppDetailEvent

    /** Create a category and put this app in it. */
    data class CreateCategory(val name: String, val colorArgb: Long) : AppDetailEvent
    data class SelectKind(val kind: PeriodKind) : AppDetailEvent
    data object Previous : AppDetailEvent
    data object Next : AppDetailEvent
    data object GoToNow : AppDetailEvent
    data class SelectPeriod(val period: UsagePeriod) : AppDetailEvent

    /** DNT-03: stop detailed tracking; [keepTotals] keeps foreground time per day (the default), else erase all. */
    data class StopTracking(val keepTotals: Boolean) : AppDetailEvent

    /** DNT-07: store detail again from now on. */
    data object TrackAgain : AppDetailEvent

    /** Screen became visible: re-read the clock (rolling windows, "today") and pull fresh events (RANGE-13). */
    data object Resumed : AppDetailEvent
}

/** DNT-03: the conversion's progress; DONE leaves the screen, FAILED says nothing was changed. */
enum class StopTrackingState { IDLE, WORKING, DONE, FAILED }

private val OPEN_CAP = setOf(RuleStatus.ON_TRACK, RuleStatus.WARNING)
