package com.vkoukoutsas.taskmonium.core.designsystem

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.vkoukoutsas.taskmonium.core.designsystem.component.Bar
import com.vkoukoutsas.taskmonium.core.designsystem.component.BarChart
import com.vkoukoutsas.taskmonium.core.designsystem.component.EmptyState
import com.vkoukoutsas.taskmonium.core.designsystem.component.SectionHeader
import com.vkoukoutsas.taskmonium.core.designsystem.component.SwitchListItem
import com.vkoukoutsas.taskmonium.core.designsystem.theme.TaskmoniumTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * INFRA-13: the design system's components in the brand theme, light and dark. A plain test run only renders them;
 * `recordRoborazziDebug` writes the goldens and `verifyRoborazziDebug` fails on a visual change.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h640dp-xhdpi")
class DesignSystemScreenshotTest {

    @Test
    fun emptyState() = both("empty_state") {
        EmptyState(
            icon = Icons.Outlined.Lock,
            title = "Usage access is off",
            body = "Taskmonium can't see app usage until you allow \"Usage access\" in Android settings.",
            actionLabel = "Allow usage access",
            onAction = {},
        )
    }

    @Test
    fun barChart() = both("bar_chart") {
        val week = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        BarChart(
            bars = week.mapIndexed { i, day -> Bar(day, (i % 4 + 1) * 30f, highlighted = i == 3) },
            contentDescription = "Screen time per day",
            modifier = Modifier.padding(16.dp),
            valueLabel = { "${it.toInt()}m" },
        )
    }

    @Test
    fun listParts() = both("list_parts") {
        androidx.compose.foundation.layout.Column {
            SectionHeader("Tracking")
            SwitchListItem(title = "Track this app", checked = true, onCheckedChange = {})
        }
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
}
