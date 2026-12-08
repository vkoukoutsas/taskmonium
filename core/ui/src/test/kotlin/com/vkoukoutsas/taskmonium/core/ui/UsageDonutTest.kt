package com.vkoukoutsas.taskmonium.core.ui

import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.AppUsage
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.CategoryUsage
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h640dp-xhdpi")
class UsageDonutTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `arcs are exact shares and each app sits inside its category`() {
        val layout = donutLayout(sampleGroups())
        assertThat(layout.totalMillis).isEqualTo(145 * MINUTE)
        assertThat(layout.outer.sumOf { it.sweepDegrees.toDouble() }).isWithin(0.01).of(360.0)
        assertThat(layout.inner.sumOf { it.sweepDegrees.toDouble() }).isWithin(0.01).of(360.0)
        layout.inner.forEach { app ->
            val category = layout.outer.single { it.groupIndex == app.groupIndex }
            assertThat(app.startDegrees).isAtLeast(category.startDegrees - EPS)
            assertThat(
                app.startDegrees + app.sweepDegrees,
            ).isAtMost(category.startDegrees + category.sweepDegrees + EPS)
        }
        // Social: 80 of 145 minutes.
        assertThat(layout.outer.first().sweepDegrees).isWithin(0.01f).of(80f / 145 * 360)
    }

    @Test
    fun `tiny apps of a category merge into one N more arc, a single tiny app keeps its own`() {
        val social = Category(1, "Social", 0xFF1E88E5)
        val apps = listOf(app("big", 600, 1)) + (1..3).map { app("tiny$it", 1, 1) }
        val layout = donutLayout(listOf(CategoryUsage(social, 603 * MINUTE, apps)))
        assertThat(layout.inner.map { it.packageName to it.moreCount }).containsExactly("big" to 0, null to 3).inOrder()

        val one =
            donutLayout(listOf(CategoryUsage(social, 601 * MINUTE, listOf(app("big", 600, 1), app("tiny", 1, 1)))))
        assertThat(one.inner.map { it.packageName }).containsExactly("big", "tiny").inOrder()
    }

    @Test
    fun `hit test finds the slice under an angle on each ring`() {
        val layout = donutLayout(sampleGroups())
        assertThat(layout.sliceAt(10f, innerRing = false)?.groupIndex).isEqualTo(0)
        assertThat(layout.sliceAt(10f, innerRing = true)?.packageName).isEqualTo("insta")
        assertThat(layout.sliceAt(359f, innerRing = false)?.groupIndex).isEqualTo(2)
        assertThat(layout.sliceAt(-1f, innerRing = false)?.groupIndex).isEqualTo(2) // wraps around
        assertThat(donutLayout(emptyList()).sliceAt(0f, innerRing = false)).isNull()
    }

    @Test
    fun `TalkBack hears each category with its share and time, Other by name`() {
        val res = ApplicationProvider.getApplicationContext<android.content.Context>().resources
        val text = donutDescription(res, sampleGroups())
        assertThat(text).startsWith("Social 55 %, 1 hour 20 minutes")
        assertThat(text).contains("Other 14 %")
        assertThat(donutDescription(res, emptyList())).isEqualTo("No usage")
    }

    @Test
    fun `the chart is one described node and taps reach categories and apps`() {
        var category: Category? = Category(-9, "none", 0)
        var app: String? = null
        compose.setContent {
            TaskmoniumTheme {
                UsageDonut(sampleGroups(), "2:25", onCategoryClick = { category = it }, onAppClick = { app = it })
            }
        }
        compose.onNodeWithContentDescription("Social", substring = true)
            .assertContentDescriptionContains("Games", substring = true)
        val node = compose.onNodeWithContentDescription("Social", substring = true)
        // Just right of 12 o'clock: the outer ring is Social, the inner ring its biggest app.
        node.performTouchInput { click(center.copy(x = center.x + 8f, y = center.y - 117.dp.toPx())) }
        assertThat(category?.name).isEqualTo("Social")
        node.performTouchInput { click(center.copy(x = center.x + 8f, y = center.y - 80.dp.toPx())) }
        assertThat(app).isEqualTo("insta")
        compose.onRoot() // still composed after the taps
    }

    companion object {
        private const val MINUTE = 60_000L
        private const val EPS = 0.01f

        private fun app(pkg: String, minutes: Long, category: Long?) =
            AppUsage(TrackedApp(pkg, pkg, categoryId = category), minutes * MINUTE, 1, 0)

        /** Social 80 min (insta 50, tiktok 30), Games 45 min, Other 20 min. */
        fun sampleGroups(): List<CategoryUsage> = listOf(
            CategoryUsage(
                Category(1, "Social", 0xFF1E88E5),
                80 * MINUTE,
                listOf(app("insta", 50, 1), app("tiktok", 30, 1)),
            ),
            CategoryUsage(Category(2, "Games", 0xFF5E35B1), 45 * MINUTE, listOf(app("chess", 45, 2))),
            CategoryUsage(null, 20 * MINUTE, listOf(app("browser", 20, null))),
        )
    }
}
