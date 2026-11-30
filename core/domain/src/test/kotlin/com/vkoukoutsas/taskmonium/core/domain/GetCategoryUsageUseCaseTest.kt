package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.DailyUsage
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import org.junit.Test
import java.time.LocalDate

class GetCategoryUsageUseCaseTest {
    @Test
    fun `groups by category, biggest first, uncategorized last`() {
        val social = Category(1, "Social", 0xFF0000)
        val games = Category(2, "Games", 0x00FF00)
        val usage = DailyUsage(
            date = LocalDate.of(2026, 11, 30),
            apps = listOf(
                AppUsage(TrackedApp("other", "Other"), 100_000, 1, 0),
                AppUsage(TrackedApp("insta", "Instagram", categoryId = 1), 10_000, 1, 0),
                AppUsage(TrackedApp("chess", "Chess", categoryId = 2), 50_000, 1, 0),
            ),
        )
        val result = GetCategoryUsageUseCase.group(usage, listOf(social, games))
        assertThat(result.map { it.category?.name }).containsExactly("Games", "Social", null).inOrder()
        assertThat(result.last().foregroundMillis).isEqualTo(100_000)
    }
}
