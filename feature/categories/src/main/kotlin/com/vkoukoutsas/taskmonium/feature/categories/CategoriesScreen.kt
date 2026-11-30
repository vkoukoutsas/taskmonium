package com.vkoukoutsas.taskmonium.feature.categories

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme

/**
 * Milestone M2 (docs/features/categories.md). Planned:
 *   CAT-01 list categories with today's time per category (GetCategoryUsageUseCase, already implemented)
 *   CAT-02 seed default categories from the apps' declared system category (CategoryRepository.seedDefaultsIfEmpty)
 *   CAT-03 assign an app to a category (from app detail and from here)
 *   CAT-04 category breakdown chart on Today
 *   CAT-05 create / rename / recolor / delete categories
 * TODO(CAT-01): replace this placeholder with CategoriesViewModel + list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CategoriesScreen(modifier: Modifier = Modifier) {
    Scaffold(modifier = modifier, topBar = { TopAppBar(title = { Text("Categories") }) }) { padding ->
        EmptyState(
            icon = Icons.Outlined.Category,
            title = "Categories are coming",
            body = "Group apps into Social, Work, Games, Learning... and see how much time each group takes.",
            modifier = Modifier.padding(padding),
        )
    }
}

@Preview
@Composable
private fun CategoriesPreview() {
    TaskmoniumTheme { CategoriesScreen() }
}
