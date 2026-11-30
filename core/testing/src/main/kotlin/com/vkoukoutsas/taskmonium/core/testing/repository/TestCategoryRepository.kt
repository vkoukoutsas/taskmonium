package com.vkoukoutsas.taskmonium.core.testing.repository

import com.vkoukoutsas.taskmonium.core.data.repository.CategoryRepository
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.DefaultCategories
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * In-memory fake. [onDelete] lets a test mirror the FK's SET NULL in its [TestAppRepository]
 * (`TestCategoryRepository(onDelete = apps::clearCategory)`); [rules] gets the CAT-07 rule resolution.
 */
class TestCategoryRepository(
    private val onDelete: (Long) -> Unit = {},
    private val rules: TestUsageRuleRepository? = null,
) : CategoryRepository {
    private val categories = MutableStateFlow<List<Category>>(emptyList())
    private var nextId = 1L
    var seeded = false
        private set
    var seedCalls = 0
        private set

    fun current(): List<Category> = categories.value

    fun setCategories(list: List<Category>) {
        categories.value = list
        nextId = (list.maxOfOrNull { it.id } ?: 0) + 1
    }

    override fun observeCategories(): Flow<List<Category>> = categories.map { list -> list.sortedBy { it.sortOrder } }

    override fun observeCategory(id: Long): Flow<Category?> = categories.map { list ->
        list.firstOrNull { it.id == id }
    }

    override suspend fun saveCategory(category: Category): Long {
        if (category.id == 0L) {
            val id = nextId++
            val order = (categories.value.maxOfOrNull { it.sortOrder } ?: -1) + 1
            categories.update { it + category.copy(id = id, sortOrder = order) }
            return id
        }
        categories.update { list -> list.map { if (it.id == category.id) category else it } }
        return category.id
    }

    override suspend fun deleteCategory(id: Long, deleteRules: Boolean) {
        val category = categories.value.firstOrNull { it.id == id } ?: return
        rules?.resolveCategoryDeletion(id, category.name, deleteRules)
        categories.update { list -> list.filterNot { it.id == id } }
        onDelete(id)
    }

    override suspend fun seedDefaultsIfNeeded() {
        seedCalls++
        if (seeded) return
        if (categories.value.isEmpty()) {
            DefaultCategories.all.forEach { saveCategory(Category(0, it.name, it.colorArgb)) }
        }
        seeded = true
    }
}
