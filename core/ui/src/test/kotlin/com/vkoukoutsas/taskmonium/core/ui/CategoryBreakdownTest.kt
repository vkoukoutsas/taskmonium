package com.vkoukoutsas.taskmonium.core.ui

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.CategoryUsage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CategoryBreakdownTest {
    private val res get() = RuntimeEnvironment.getApplication().resources

    private fun group(id: Long?, minutes: Long) =
        CategoryUsage(id?.let { Category(it, "C$it", 0xFF000000 + it) }, minutes * 60_000, emptyList())

    private val groups = listOf(group(1, 5), group(2, 50), group(3, 0), group(4, 20), group(5, 10), group(null, 7))

    @Test
    fun `largest categories first, the rest as more, then Uncategorized and Other, unused left out`() {
        val segments = breakdownSegments(res, groups, otherMillis = 3 * 60_000, maxCategories = 2)

        assertThat(segments.map { it.label }).containsExactly("C2", "C4", "2 more", "Uncategorized", "Other").inOrder()
        assertThat(segments.map { it.categoryId }).containsExactly(2L, 4L, null, null, null).inOrder()
        assertThat(segments[2].millis).isEqualTo(15 * 60_000L)
        assertThat(segments.sumOf { it.millis }).isEqualTo(95 * 60_000L)
        assertThat(breakdownDescription(res, segments)).startsWith("C2 53 %, C4 21 %")
        assertThat(breakdownSegments(res, listOf(group(1, 0)))).isEmpty()
        assertThat(breakdownDescription(res, emptyList())).isEqualTo("No usage")
    }

    @Test
    @Config(qualifiers = "el")
    fun `the groups without a category are named in Greek`() {
        val segments = breakdownSegments(res, groups, otherMillis = 3 * 60_000, maxCategories = 2)

        assertThat(segments.drop(2).map { it.label }).containsExactly("2 ακόμη", "Χωρίς κατηγορία", "Άλλες").inOrder()
        assertThat(breakdownDescription(res, emptyList())).isEqualTo("Καμία χρήση")
    }
}
