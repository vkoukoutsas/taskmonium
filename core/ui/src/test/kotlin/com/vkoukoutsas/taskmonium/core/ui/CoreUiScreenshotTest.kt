package com.vkoukoutsas.taskmonium.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.PeriodStats
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** INFRA-13: shared domain UI (range selector, totals, category bar) in the brand theme, light and dark. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h640dp-xhdpi")
class CoreUiScreenshotTest {

    @Test
    fun periodHeader() = both("period_header") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PeriodSelector(selected = PeriodKind.WEEK, onSelect = {})
            PeriodStatsSummary(
                stats = PeriodStats(
                    totalMillis = 3 * HOUR + 25 * MINUTE,
                    opens = 48,
                    longestSessionMillis = 40 * MINUTE,
                    dailyAverageMillis = 29 * MINUTE,
                    averageDays = 7,
                    previousTotalMillis = 4 * HOUR,
                    isPartial = true,
                ),
                kind = PeriodKind.WEEK,
                detail = "12 apps · 48 opens",
            )
        }
    }

    @Test
    fun categoryBar() = both("category_bar") {
        CategoryBreakdownBar(
            segments = listOf(
                BreakdownSegment("Social", 80 * MINUTE, 0xFF6750A4),
                BreakdownSegment("Video", 45 * MINUTE, 0xFF00696B),
                BreakdownSegment("Uncategorized", 20 * MINUTE, null, BreakdownSegment.Kind.UNCATEGORIZED),
            ),
            modifier = Modifier.padding(16.dp),
        )
    }

    // Up to 1 % of pixels may differ: anti-aliasing varies slightly between the Windows and Linux (CI) renderers.
    @OptIn(ExperimentalRoborazziApi::class)
    private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f))

    private fun both(name: String, content: @Composable () -> Unit) {
        listOf(false, true).forEach { dark ->
            captureRoboImage("src/test/screenshots/${name}_${if (dark) "dark" else "light"}.png", options) {
                TaskmoniumTheme(darkTheme = dark) { Surface { content() } }
            }
        }
    }

    private companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
    }
}
