package com.vkoukoutsas.taskmonium.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class TopLevelDestinationTest {
    @Test
    fun `today is the first tab`() {
        assertEquals(TopLevelDestination.TODAY, TopLevelDestination.entries.first())
    }

    @Test
    fun `each tab has its own route`() {
        val routes = TopLevelDestination.entries.map { it.routeClass }
        assertEquals(routes.size, routes.toSet().size)
    }
}
