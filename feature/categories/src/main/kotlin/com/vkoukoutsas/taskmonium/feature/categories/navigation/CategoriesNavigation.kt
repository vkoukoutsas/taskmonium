package com.vkoukoutsas.taskmonium.feature.categories.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptions
import androidx.navigation.compose.composable
import com.vkoukoutsas.taskmonium.core.domain.PeriodSelection
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.feature.categories.CategoriesScreen
import com.vkoukoutsas.taskmonium.feature.categories.CategoryDetailScreen
import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable
data object CategoriesRoute

/**
 * Property names are read by CategoryDetailViewModel from SavedStateHandle: rename both together.
 * [categoryId] -1 = Uncategorized; [period] is a [PeriodSelection.encode]d value (the period shown by the list).
 */
@Serializable
data class CategoryDetailRoute(val categoryId: Long, val period: String)

fun NavController.navigateToCategories(navOptions: NavOptions? = null) = navigate(CategoriesRoute, navOptions)

fun NavController.navigateToCategoryDetail(categoryId: Long, kind: PeriodKind, anchor: LocalDate) =
    navigate(CategoryDetailRoute(categoryId, PeriodSelection(kind, anchor).encode()))

fun NavGraphBuilder.categoriesScreen(
    onCategoryClick: (categoryId: Long, kind: PeriodKind, anchor: LocalDate) -> Unit,
    onShowApps: () -> Unit = {},
    onGrantAccessClick: () -> Unit = {},
) {
    composable<CategoriesRoute> {
        CategoriesScreen(
            onCategoryClick = onCategoryClick,
            onShowApps = onShowApps,
            onGrantAccessClick = onGrantAccessClick,
        )
    }
}

fun NavGraphBuilder.categoryDetailScreen(
    onBack: () -> Unit,
    onAppClick: (packageName: String, kind: PeriodKind, anchor: LocalDate) -> Unit,
    onAddRule: (categoryId: Long) -> Unit,
    onEditRule: (ruleId: Long) -> Unit,
) {
    composable<CategoryDetailRoute> { entry ->
        CategoryDetailScreen(
            onBack = onBack,
            onAppClick = onAppClick,
            onAddRule = onAddRule,
            onEditRule = onEditRule,
            editorMessages = entry.savedStateHandle,
        )
    }
}
