package com.vkoukoutsas.taskmonium.navigation

import com.vkoukoutsas.taskmonium.feature.categories.navigation.CategoriesRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TopLevelDestinationTest {
    @Test
    fun `screen time is the first tab and holds categories`() {
        assertEquals(TopLevelDestination.SCREEN_TIME, TopLevelDestination.entries.first())
        assertTrue(CategoriesRoute::class in TopLevelDestination.SCREEN_TIME.routeClasses)
    }

    @Test
    fun `each route selects one tab`() {
        val routes = TopLevelDestination.entries.flatMap { it.routeClasses }
        assertEquals(routes.size, routes.toSet().size)
    }

    @Test
    fun `option A has four tabs, and three without fitness`() {
        assertEquals(
            listOf("SCREEN_TIME", "FITNESS", "GOALS", "SETTINGS"),
            TopLevelDestination.visible(fitnessEnabled = true).map { it.name },
        )
        assertEquals(
            listOf("SCREEN_TIME", "GOALS", "SETTINGS"),
            TopLevelDestination.visible(fitnessEnabled = false).map { it.name },
        )
    }
}
