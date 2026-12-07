package com.vkoukoutsas.taskmonium.core.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.dao.CategoryDao
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.datastore.UserPreferencesDataSource
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.DefaultCategories
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * CAT-02 / CAT-05: the real repository and the DAO's own `seedIfEmpty` transaction body, over an in-memory DAO and a
 * real DataStore. The SQL (assignment by system category) is covered by the instrumented DAO test.
 */
class CategoryRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private val dao = FakeCategoryDao()
    private val prefs = UserPreferencesDataSource(
        PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob())) { tmp.newFile("p.preferences_pb") },
    )
    private val repository = DefaultCategoryRepository(dao, prefs)

    @Test
    fun `seeds the defaults with their system categories once`() = runTest {
        repository.seedDefaultsIfNeeded()
        repository.seedDefaultsIfNeeded()
        assertThat(dao.rows.values.map { it.name }).containsExactlyElementsIn(DefaultCategories.all.map { it.name })
        assertThat(dao.assignments.first { it.second.contains("VIDEO") }.second).containsExactly("VIDEO", "AUDIO")
        assertThat(dao.assignments).hasSize(DefaultCategories.all.size)
    }

    @Test
    fun `deleting every category never brings the defaults back`() = runTest {
        repository.seedDefaultsIfNeeded()
        dao.rows.keys.toList().forEach { repository.deleteCategory(it) }
        repository.seedDefaultsIfNeeded()
        assertThat(dao.rows).isEmpty()
    }

    @Test
    fun `a retry after a crash before the flag adds nothing`() = runTest {
        dao.seedIfEmpty(listOf(CategoryEntity(name = "Social", colorArgb = 1) to listOf("SOCIAL"))) // committed
        repository.seedDefaultsIfNeeded() // flag not set yet: tries again
        assertThat(dao.rows.values.map { it.name }).containsExactly("Social")
        repository.seedDefaultsIfNeeded()
        assertThat(dao.rows).hasSize(1)
    }

    @Test
    fun `existing categories from a restore are kept and no defaults are added`() = runTest {
        repository.saveCategory(Category(0, "German learning", 0xFF43A047))
        repository.seedDefaultsIfNeeded()
        assertThat(dao.rows.values.map { it.name }).containsExactly("German learning")
    }

    @Test
    fun `deleting resolves the category's rules in the same call, disabling by default`() = runTest {
        val id = repository.saveCategory(Category(0, "German learning", 1))
        repository.deleteCategory(id)
        val other = repository.saveCategory(Category(0, "Entertainment", 2))
        repository.deleteCategory(other, deleteRules = true)
        repository.deleteCategory(404) // unknown: nothing happens
        assertThat(dao.ruleResolutions).containsExactly(
            Triple(id, "German learning", false),
            Triple(other, "", true),
        ).inOrder()
        assertThat(dao.rows).isEmpty()
    }

    @Test
    fun `new categories go last, edits keep their place`() = runTest {
        val first = repository.saveCategory(Category(0, "A", 1))
        val second = repository.saveCategory(Category(0, "B", 2))
        repository.saveCategory(Category(first, "A renamed", 3, sortOrder = 0))
        assertThat(dao.rows[first]?.name).isEqualTo("A renamed")
        assertThat(dao.rows[second]!!.sortOrder).isGreaterThan(dao.rows[first]!!.sortOrder)
    }

    @Test
    fun `an edit keeps the category's stable uid`() = runTest {
        val id = repository.saveCategory(Category(0, "A", 1))
        val uid = dao.rows.getValue(id).uid
        repository.saveCategory(Category(id, "A renamed", 3))
        assertThat(dao.rows.getValue(id).uid).isEqualTo(uid)
        assertThat(dao.rows.getValue(repository.saveCategory(Category(0, "B", 2))).uid).isNotEqualTo(uid)
    }

    private class FakeCategoryDao : CategoryDao {
        val rows = linkedMapOf<Long, CategoryEntity>()
        val assignments = mutableListOf<Pair<Long, List<String>>>()
        private val changes = MutableStateFlow(0)
        private var nextId = 1L

        override fun observeAll(): Flow<List<CategoryEntity>> = changes.map { rows.values.toList() }
        override fun observeById(id: Long): Flow<CategoryEntity?> = changes.map { rows[id] }
        override suspend fun all(): List<CategoryEntity> = rows.values.toList()
        override suspend fun uidOf(id: Long): String? = rows[id]?.uid
        override suspend fun count(): Int = rows.size
        override suspend fun maxSortOrder(): Int = rows.values.maxOfOrNull { it.sortOrder } ?: -1
        override suspend fun upsert(category: CategoryEntity): Long {
            if (category.id == 0L) return insert(category)
            rows[category.id] = category
            changes.value++
            return category.id
        }
        override suspend fun insert(category: CategoryEntity): Long {
            val id = nextId++
            rows[id] = category.copy(id = id)
            changes.value++
            return id
        }
        override suspend fun pauseCombinedForCategory(categoryId: Long) = Unit
        override suspend fun delete(id: Long) {
            rows.remove(id)
            changes.value++
        }
        override suspend fun assignUncategorized(categoryId: Long, systemCategories: List<String>) {
            assignments += categoryId to systemCategories
        }
        val ruleResolutions = mutableListOf<Triple<Long, String, Boolean>>()
        override suspend fun disableRulesFor(categoryId: Long, categoryName: String) {
            ruleResolutions += Triple(categoryId, categoryName, false)
        }
        override suspend fun deleteRulesFor(categoryId: Long) {
            ruleResolutions += Triple(categoryId, "", true)
        }
    }
}
