package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import org.junit.Test

class GetCategoryUsageUseCaseTest {
    private val social = Category(1, "Social", 0xFF0000, sortOrder = 0)
    private val games = Category(2, "Games", 0x00FF00, sortOrder = 1)
    private val learning = Category(3, "German learning", 0x0000FF, sortOrder = 2)
    private val news = Category(4, "News", 0x0000FF, sortOrder = 3)

    @Test
    fun `groups by category, biggest first, unused in their order, uncategorized last`() {
        val apps = listOf(
            AppUsage(TrackedApp("other", "Other"), 100_000, 1, 0),
            AppUsage(TrackedApp("insta", "Instagram", categoryId = 1), 10_000, 1, 0),
            AppUsage(TrackedApp("chess", "Chess", categoryId = 2), 50_000, 1, 0),
        )
        val result = GetCategoryUsageUseCase.group(apps, listOf(social, games, learning, news))
        assertThat(result.map { it.category?.name })
            .containsExactly("Games", "Social", "German learning", "News", null).inOrder()
        assertThat(result.last().foregroundMillis).isEqualTo(100_000)
        assertThat(result[2].foregroundMillis).isEqualTo(0)
    }

    @Test
    fun `groups add up to the total and an unknown category id counts as uncategorized`() {
        val apps = listOf(
            AppUsage(TrackedApp("insta", "Instagram", categoryId = 1), 10_000, 1, 0),
            AppUsage(TrackedApp("gone", "Gone", categoryId = 99), 7_000, 1, 0),
        )
        val result = GetCategoryUsageUseCase.group(apps, listOf(social))
        assertThat(result.sumOf { it.foregroundMillis }).isEqualTo(apps.sumOf { it.foregroundMillis })
        assertThat(result.last().category).isNull()
        assertThat(result.last().apps.map { it.app.packageName }).containsExactly("gone")
    }

    @Test
    fun `no uncategorized group when every app has a category`() {
        val apps = listOf(AppUsage(TrackedApp("insta", "Instagram", categoryId = 1), 10_000, 1, 0))
        assertThat(GetCategoryUsageUseCase.group(apps, listOf(social)).map { it.category }).containsExactly(social)
    }
}
