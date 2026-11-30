package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.CategoryUsage
import com.vkoukoutsas.taskmonium.core.model.DailyUsage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import javax.inject.Inject

/** One day's usage grouped by category, most used first; "Uncategorized" (category = null) last (CAT-04). */
class GetCategoryUsageUseCase @Inject constructor(
    private val usageRepository: UsageRepository,
    private val categoryRepository: CategoryRepository,
) {
    operator fun invoke(date: LocalDate): Flow<List<CategoryUsage>> =
        combine(usageRepository.observeDailyUsage(date), categoryRepository.observeCategories()) { usage, categories ->
            group(usage, categories)
        }

    companion object {
        fun group(usage: DailyUsage, categories: List<Category>): List<CategoryUsage> {
            val byId = categories.associateBy { it.id }
            val (categorized, uncategorized) = usage.apps
                .groupBy { app -> app.app.categoryId?.let(byId::get) }
                .map { (category, apps) -> CategoryUsage(category, apps.sumOf { it.foregroundMillis }, apps) }
                .partition { it.category != null }
            return categorized.sortedByDescending { it.foregroundMillis } + uncategorized
        }
    }
}
