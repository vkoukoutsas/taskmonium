package com.vkoukoutsas.taskmonium.feature.appdetail.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.vkoukoutsas.taskmonium.core.domain.PeriodSelection
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.feature.appdetail.AppDetailScreen
import kotlinx.serialization.Serializable
import java.time.LocalDate

/**
 * Property names are read by AppDetailViewModel from SavedStateHandle: rename both together.
 * [period] is a [PeriodSelection.encode]d value, so App detail opens on the range shown by the caller (RANGE-08).
 */
@Serializable
data class AppDetailRoute(val packageName: String, val period: String)

fun NavController.navigateToAppDetail(packageName: String, kind: PeriodKind, anchor: LocalDate) =
    navigate(AppDetailRoute(packageName, PeriodSelection(kind, anchor).encode()))

fun NavGraphBuilder.appDetailScreen(
    onBack: () -> Unit,
    onAddRule: (packageName: String) -> Unit,
    onEditRule: (ruleId: Long) -> Unit,
    onCategoryClick: (categoryId: Long, kind: PeriodKind, anchor: LocalDate) -> Unit = { _, _, _ -> },
) {
    composable<AppDetailRoute> { entry ->
        AppDetailScreen(onBack, onAddRule, onEditRule, onCategoryClick, editorMessages = entry.savedStateHandle)
    }
}
