package com.vkoukoutsas.taskmonium.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** CAT-02: an app seen after the seeding is offered the category it would have been seeded into. */
class CategorySuggestionTest {
    private val social = Category(1, "Social", 0xFF1E88E5)
    private val games = Category(2, "games", 0xFF5E35B1) // the user changed the case only
    private val categories = listOf(social, games)
    private fun app(system: SystemAppCategory, categoryId: Long? = null) =
        TrackedApp("pkg", "App", categoryId = categoryId, systemCategory = system)

    @Test
    fun `an uncategorized app gets the default category of its declared kind`() {
        assertThat(DefaultCategories.suggestionFor(app(SystemAppCategory.SOCIAL), categories)).isEqualTo(social)
        assertThat(DefaultCategories.suggestionFor(app(SystemAppCategory.GAME), categories)).isEqualTo(games)
    }

    @Test
    fun `no suggestion with a category, without a declared kind, or when that category is gone`() {
        assertThat(DefaultCategories.suggestionFor(app(SystemAppCategory.SOCIAL, categoryId = 2), categories)).isNull()
        assertThat(DefaultCategories.suggestionFor(app(SystemAppCategory.UNDEFINED), categories)).isNull()
        assertThat(DefaultCategories.suggestionFor(app(SystemAppCategory.ACCESSIBILITY), categories)).isNull()
        assertThat(DefaultCategories.suggestionFor(app(SystemAppCategory.NEWS), categories)).isNull() // deleted
    }
}
