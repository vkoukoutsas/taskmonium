package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.CategoryUsage
import com.vkoukoutsas.taskmonium.core.model.TimeRange
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

/**
 * Usage in a range grouped by category (CAT-01): most used first, then unused categories in their own order,
 * "Uncategorized" (category = null) last. Uses the same clipped, viewing-zone, non-hidden app totals as the usage
 * screen, so groups add up to its total. Past periods use the apps' current categories (CAT-06, ADR-0013).
 */
class GetCategoryUsageUseCase @Inject constructor(
    private val usageRepository: UsageRepository,
    private val categoryRepository: CategoryRepository,
) {
    operator fun invoke(range: TimeRange): Flow<List<CategoryUsage>> = combine(
        usageRepository.observeAppUsageInRange(range),
        categoryRepository.observeCategories(),
    ) { apps, categories -> group(apps, categories) }

    companion object {
        fun group(apps: List<AppUsage>, categories: List<Category>): List<CategoryUsage> {
            val byId = categories.associateBy { it.id }
            // An id with no category row (deleted while a query was in flight) counts as Uncategorized.
            val grouped = apps.groupBy { app -> app.app.categoryId?.takeIf { it in byId } }
            val categorized = categories
                .map { category ->
                    val members = grouped[category.id].orEmpty()
                    CategoryUsage(category, members.sumOf { it.foregroundMillis }, members)
                }
                .sortedByDescending { it.foregroundMillis } // stable: unused ones keep the categories' order
            val uncategorized = grouped[null]?.let { CategoryUsage(null, it.sumOf { a -> a.foregroundMillis }, it) }
            return categorized + listOfNotNull(uncategorized)
        }

        /**
         * TODAY-06: the Screen time donut and its list. [apps] includes hidden apps (`includeExcluded`). Used
         * categories only, most used first, each with its apps most used first; **Other** (category = null) last,
         * holding the uncategorized apps and every hidden app (launchers, system surfaces), whatever its category.
         * Apps without time are left out. Not-tracked apps never appear: their sessions aren't stored, and their
         * kept daily totals (`PeriodUsage.other`) are not passed in.
         */
        fun breakdown(apps: List<AppUsage>, categories: List<Category>): List<CategoryUsage> {
            val byId = categories.associateBy { it.id }
            val used = apps.filter { it.foregroundMillis > 0 }
                .sortedWith(compareByDescending<AppUsage> { it.foregroundMillis }.thenBy { it.app.packageName })
            val grouped = used.groupBy { app -> app.app.categoryId?.takeIf { it in byId && !app.app.isExcluded } }
            val categorized = grouped.entries
                .mapNotNull { (id, members) -> id?.let { CategoryUsage(byId.getValue(it), members.total(), members) } }
                .sortedWith(compareByDescending<CategoryUsage> { it.foregroundMillis }.thenBy { it.category?.id })
            val other = grouped[null]?.let { CategoryUsage(null, it.total(), it) }
            return categorized + listOfNotNull(other)
        }

        private fun List<AppUsage>.total(): Long = sumOf { it.foregroundMillis }
    }
}
