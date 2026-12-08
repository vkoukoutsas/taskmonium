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

    // ---- TODAY-06 ----

    @Test
    fun `breakdown keeps used categories, biggest first, and puts uncategorized and hidden apps under Other`() {
        val apps = listOf(
            AppUsage(TrackedApp("insta", "Instagram", categoryId = 1), 10_000, 1, 0),
            AppUsage(TrackedApp("tiktok", "TikTok", categoryId = 1), 30_000, 1, 0),
            AppUsage(TrackedApp("chess", "Chess", categoryId = 2), 50_000, 1, 0),
            AppUsage(TrackedApp("browser", "Browser"), 5_000, 1, 0),
            AppUsage(TrackedApp("launcher", "Launcher", isExcluded = true), 8_000, 1, 0),
            AppUsage(TrackedApp("hiddenSocial", "Hidden", categoryId = 1, isExcluded = true), 2_000, 1, 0),
            AppUsage(TrackedApp("gone", "Gone", categoryId = 99), 1_000, 1, 0),
            AppUsage(TrackedApp("idle", "Idle", categoryId = 3), 0, 0, 0),
        )
        val result = GetCategoryUsageUseCase.breakdown(apps, listOf(social, games, learning, news))

        assertThat(result.map { it.category?.name }).containsExactly("Games", "Social", null).inOrder()
        assertThat(result[1].apps.map { it.app.packageName }).containsExactly("tiktok", "insta").inOrder()
        assertThat(result.last().apps.map { it.app.packageName })
            .containsExactly("launcher", "browser", "hiddenSocial", "gone").inOrder()
        assertThat(result.sumOf { it.foregroundMillis }).isEqualTo(apps.sumOf { it.foregroundMillis })
        result.forEach { group ->
            assertThat(group.foregroundMillis).isEqualTo(group.apps.sumOf { it.foregroundMillis })
        }
    }

    @Test
    fun `breakdown is empty without usage and has no Other when every app is categorized`() {
        assertThat(GetCategoryUsageUseCase.breakdown(emptyList(), listOf(social))).isEmpty()
        val apps = listOf(AppUsage(TrackedApp("insta", "Instagram", categoryId = 1), 10_000, 1, 0))
        assertThat(GetCategoryUsageUseCase.breakdown(apps, listOf(social)).map { it.category }).containsExactly(social)
    }
}
