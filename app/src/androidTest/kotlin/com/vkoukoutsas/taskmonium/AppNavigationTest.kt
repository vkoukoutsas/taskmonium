package com.vkoukoutsas.taskmonium

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end journeys on the Pixel 9 / API 37 managed device (./gradlew pixel9Api37DebugAndroidTest).
 * Usage access is granted with an app-op shell command, the same thing the Settings toggle does.
 */
@RunWith(AndroidJUnit4::class)
class AppNavigationTest {

    @Before
    fun grantUsageAccess() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val pkg = instrumentation.targetContext.packageName
        instrumentation.uiAutomation.executeShellCommand("appops set $pkg GET_USAGE_STATS allow").close()
    }

    @Test
    @Ignore(
        "TODO(INFRA-06): HiltAndroidRule + createAndroidComposeRule<MainActivity>: onboarding -> Today -> tabs -> app detail",
    )
    fun onboardingThenTodayThenAppDetail() = Unit
}
