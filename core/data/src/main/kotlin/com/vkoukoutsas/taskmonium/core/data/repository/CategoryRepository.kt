package com.vkoukoutsas.taskmonium.core.data.repository

import com.vkoukoutsas.taskmonium.core.data.mapping.toCategory
import com.vkoukoutsas.taskmonium.core.data.mapping.toEntity
import com.vkoukoutsas.taskmonium.core.database.dao.CategoryDao
import com.vkoukoutsas.taskmonium.core.model.Category
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** User-defined app categories (CAT epic). */
interface CategoryRepository {
    fun observeCategories(): Flow<List<Category>>

    /** Insert (id = 0) or update. Returns the id. */
    suspend fun saveCategory(category: Category): Long

    /** Apps in the category become "Uncategorized" (FK ON DELETE SET NULL). */
    suspend fun deleteCategory(id: Long)

    /**
     * CAT-02: on first run create Social / Entertainment / Games / Productivity / ... and assign apps by their
     * declared system category.
     */
    suspend fun seedDefaultsIfEmpty()
}

internal class DefaultCategoryRepository @Inject constructor(private val categoryDao: CategoryDao) :
    CategoryRepository {
    override fun observeCategories(): Flow<List<Category>> =
        categoryDao.observeAll().map { list -> list.map { it.toCategory() } }

    override suspend fun saveCategory(category: Category): Long = categoryDao.upsert(category.toEntity())

    override suspend fun deleteCategory(id: Long) = categoryDao.delete(id)

    override suspend fun seedDefaultsIfEmpty() {
        if (categoryDao.count() > 0) return
        TODO("CAT-02")
    }
}
