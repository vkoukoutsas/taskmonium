package com.vkoukoutsas.taskmonium.core.data.repository

import com.vkoukoutsas.taskmonium.core.data.mapping.toCategory
import com.vkoukoutsas.taskmonium.core.data.mapping.toEntity
import com.vkoukoutsas.taskmonium.core.database.dao.CategoryDao
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.datastore.UserPreferencesDataSource
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.DefaultCategories
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** User-defined app categories (CAT epic). */
interface CategoryRepository {
    fun observeCategories(): Flow<List<Category>>

    fun observeCategory(id: Long): Flow<Category?>

    /** Insert (id = 0, placed last) or update. Returns the id. */
    suspend fun saveCategory(category: Category): Long

    /**
     * CAT-07: deletes the category and, in the same transaction, deletes its rules ([deleteRules]) or disables them
     * as retargetable drafts (default). Apps in it become "Uncategorized" (FK ON DELETE SET NULL).
     */
    suspend fun deleteCategory(id: Long, deleteRules: Boolean = false)

    /**
     * CAT-02: the first time only, create Social / Entertainment / Games / ... and put apps in them by their declared
     * system category. Never again afterwards, also after the user deleted every category.
     */
    suspend fun seedDefaultsIfNeeded()
}

internal class DefaultCategoryRepository @Inject constructor(
    private val categoryDao: CategoryDao,
    private val preferences: UserPreferencesDataSource,
) : CategoryRepository {
    override fun observeCategories(): Flow<List<Category>> =
        categoryDao.observeAll().map { list -> list.map { it.toCategory() } }

    override fun observeCategory(id: Long): Flow<Category?> = categoryDao.observeById(id).map { it?.toCategory() }

    override suspend fun saveCategory(category: Category): Long = if (category.id == 0L) {
        categoryDao.insert(category.copy(sortOrder = categoryDao.maxSortOrder() + 1).toEntity())
    } else {
        // DATA-06: an edit keeps the category's stable uid (a new entity would get a fresh one).
        val entity = category.toEntity()
        categoryDao.upsert(categoryDao.uidOf(category.id)?.let { entity.copy(uid = it) } ?: entity)
        category.id
    }

    override suspend fun deleteCategory(id: Long, deleteRules: Boolean) {
        val name = categoryDao.observeById(id).first()?.name ?: return
        categoryDao.deleteWithRules(id, name, deleteRules)
    }

    override suspend fun seedDefaultsIfNeeded() {
        if (preferences.categoriesSeeded.first()) return
        // The DAO only seeds an empty table, so a retry after a crash before the flag is written changes nothing.
        categoryDao.seedIfEmpty(
            DefaultCategories.all.mapIndexed { index, default ->
                CategoryEntity(name = default.name, colorArgb = default.colorArgb, sortOrder = index) to
                    default.systemCategories.map { it.name }
            },
        )
        preferences.setCategoriesSeeded()
    }
}
