package com.vkoukoutsas.taskmonium.feature.categories.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavOptions
import androidx.navigation.compose.composable
import com.vkoukoutsas.taskmonium.feature.categories.CategoriesScreen
import kotlinx.serialization.Serializable

@Serializable
data object CategoriesRoute

fun NavController.navigateToCategories(navOptions: NavOptions? = null) = navigate(CategoriesRoute, navOptions)

fun NavGraphBuilder.categoriesScreen() {
    composable<CategoriesRoute> { CategoriesScreen() }
}
