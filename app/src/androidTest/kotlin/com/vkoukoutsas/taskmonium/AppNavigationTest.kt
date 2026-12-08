package com.vkoukoutsas.taskmonium

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.vkoukoutsas.taskmonium.core.data.repository.UserDataRepository
import com.vkoukoutsas.taskmonium.core.database.TaskmoniumDatabase
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.datastore.di.AutoBackupPrefs
import com.vkoukoutsas.taskmonium.core.datastore.di.HealthSyncPrefs
import com.vkoukoutsas.taskmonium.core.datastore.di.IngestionPrefs
import com.vkoukoutsas.taskmonium.core.datastore.di.NotificationPrefs
import com.vkoukoutsas.taskmonium.core.datastore.di.UserPrefs
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import com.vkoukoutsas.taskmonium.core.ui.R as UiR
import com.vkoukoutsas.taskmonium.feature.appdetail.R as AppDetailR
import com.vkoukoutsas.taskmonium.feature.fitness.R as FitnessR
import com.vkoukoutsas.taskmonium.feature.goals.R as GoalsR
import com.vkoukoutsas.taskmonium.feature.onboarding.R as OnboardingR
import com.vkoukoutsas.taskmonium.feature.settings.R as SettingsR
import com.vkoukoutsas.taskmonium.feature.today.R as TodayR

/**
 * End-to-end journeys on the Pixel 8 Pro / API 37 managed device (`./gradlew pixel8ProApi37DebugAndroidTest`).
 * Usage access is controlled with an app-op shell command before launching [MainActivity].
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class AppNavigationTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createEmptyComposeRule()

    @Inject lateinit var database: TaskmoniumDatabase

    @Inject lateinit var userDataRepository: UserDataRepository

    @Inject
    @field:UserPrefs
    lateinit var userPrefs: DataStore<Preferences>

    @Inject
    @field:IngestionPrefs
    lateinit var ingestionPrefs: DataStore<Preferences>

    @Inject
    @field:HealthSyncPrefs
    lateinit var healthSyncPrefs: DataStore<Preferences>

    @Inject
    @field:NotificationPrefs
    lateinit var notificationPrefs: DataStore<Preferences>

    @Inject
    @field:AutoBackupPrefs
    lateinit var autoBackupPrefs: DataStore<Preferences>

    private val targetContext: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            withContext(Dispatchers.IO) {
                database.clearAllTables()
            }
            userPrefs.edit { it.clear() }
            ingestionPrefs.edit { it.clear() }
            healthSyncPrefs.edit { it.clear() }
            notificationPrefs.edit { it.clear() }
            autoBackupPrefs.edit { it.clear() }
        }
    }

    @After
    fun tearDown() {
        setUsageAccess(allowed = true)
    }

    @Test
    fun coldStartOnboarding_throughTabs_andAppDetail() {
        // Start with GET_USAGE_STATS denied so Onboarding remains deterministically visible until completed.
        setUsageAccess(allowed = false)
        seedUsageSession()

        ActivityScenario.launch(MainActivity::class.java).use {
            completeOnboardingWithUsageAccess()
            verifyTopLevelTabs()
            verifyAppDetailHideUndoAndBack()
        }
    }

    @Test
    fun usageAccessDenied_withCompletedOnboarding_showsNoUsageAccessOnToday() {
        setUsageAccess(allowed = false)
        runBlocking { userDataRepository.setOnboardingCompleted() }

        ActivityScenario.launch(MainActivity::class.java).use {
            val noAccessTitle = targetContext.getString(TodayR.string.today_no_access_title)
            val allowAccessLabel = targetContext.getString(TodayR.string.today_allow_access)
            waitUntilNodeExists(hasText(noAccessTitle))
            composeRule.onNodeWithText(noAccessTitle).assertIsDisplayed()
            composeRule.onNodeWithText(allowAccessLabel).assertIsDisplayed()

            composeRule.onNodeWithText(allowAccessLabel).performClick()
            val onboardingTitle = targetContext.getString(OnboardingR.string.onboarding_title)
            waitUntilNodeExists(hasText(onboardingTitle))
            composeRule.onNodeWithText(onboardingTitle).assertIsDisplayed()
        }
    }

    private fun completeOnboardingWithUsageAccess() {
        val onboardingTitle = targetContext.getString(OnboardingR.string.onboarding_title)
        val allowAccess = targetContext.getString(OnboardingR.string.onboarding_allow_access)
        val skipUsage = targetContext.getString(OnboardingR.string.onboarding_not_now)
        val hcTitle = targetContext.getString(OnboardingR.string.onboarding_hc_title)
        val hcNotNow = targetContext.getString(OnboardingR.string.onboarding_hc_not_now)
        val dayChip = targetContext.getString(UiR.string.ui_chip_day)

        waitUntilNodeExists(hasText(onboardingTitle))
        composeRule.onNodeWithText(onboardingTitle).assertIsDisplayed()
        composeRule.onNodeWithText(allowAccess).assertIsDisplayed()

        setUsageAccess(allowed = true)
        composeRule.onNodeWithText(skipUsage).performClick()

        // First run offers Health Connect when available on the device, otherwise goes straight to Today.
        composeRule.waitUntil(WAIT_TIMEOUT_MS) {
            nodeExists(hasText(hcTitle)) || nodeExists(hasText(dayChip))
        }
        if (nodeExists(hasText(hcTitle))) {
            composeRule.onNodeWithText(hcNotNow).performClick()
        }

        waitUntilNodeExists(hasText(dayChip))
        waitUntilAppVisibleOnToday(SEED_LABEL)
    }

    private fun verifyTopLevelTabs() {
        val fitnessTab = targetContext.getString(R.string.tab_fitness)
        val goalsTab = targetContext.getString(R.string.tab_goals)
        val settingsTab = targetContext.getString(R.string.tab_settings)
        val screenTimeTab = targetContext.getString(R.string.tab_screen_time)

        composeRule.onNode(hasContentDescription(fitnessTab) and isSelectable()).performClick()
        waitUntilFitnessRendered()

        composeRule.onNode(hasContentDescription(goalsTab) and isSelectable()).performClick()
        val goalsAdd = targetContext.getString(GoalsR.string.goals_add)
        val goalsCombined = targetContext.getString(GoalsR.string.goals_tab_combined)
        waitUntilNodeExists(hasText(goalsAdd))
        composeRule.onNodeWithText(goalsAdd).assertIsDisplayed()
        composeRule.onNodeWithText(goalsCombined).assertIsDisplayed()

        composeRule.onNode(hasContentDescription(settingsTab) and isSelectable()).performClick()
        val usageAccessRow = targetContext.getString(SettingsR.string.settings_usage_access)
        waitUntilNodeExists(hasText(usageAccessRow))
        composeRule.onNodeWithText(usageAccessRow).assertIsDisplayed()

        composeRule.onNode(hasContentDescription(screenTimeTab) and isSelectable()).performClick()
        waitUntilNodeExists(hasText(targetContext.getString(UiR.string.ui_chip_day)))
        waitUntilAppVisibleOnToday(SEED_LABEL)
    }

    private fun verifyAppDetailHideUndoAndBack() {
        composeRule.onNodeWithText(SEED_LABEL).performClick()

        val moreOptions = targetContext.getString(AppDetailR.string.appdetail_more_options)
        val hideLabel = targetContext.getString(AppDetailR.string.appdetail_hide)
        val undoLabel = targetContext.getString(AppDetailR.string.appdetail_undo)
        val hiddenNoGoals = targetContext.getString(AppDetailR.string.appdetail_hidden_no_goals)
        val backDesc = targetContext.getString(AppDetailR.string.appdetail_back)

        waitUntilNodeExists(hasContentDescription(moreOptions))
        composeRule.onNodeWithText(SEED_LABEL).assertIsDisplayed()

        composeRule.onNodeWithContentDescription(moreOptions).performClick()
        waitUntilNodeExists(hasText(hideLabel))
        composeRule.onNodeWithText(hideLabel).performClick()

        waitUntilNodeExists(hasText(undoLabel))
        composeRule.onNodeWithText(undoLabel).performClick()
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { !nodeExists(hasText(hiddenNoGoals)) }

        composeRule.onNodeWithContentDescription(backDesc).performClick()
        waitUntilNodeExists(hasText(targetContext.getString(UiR.string.ui_chip_day)))
        waitUntilAppVisibleOnToday(SEED_LABEL)
    }

    private fun waitUntilFitnessRendered() {
        val fitnessMarkers = listOf(
            FitnessR.string.fitness_connect_title,
            FitnessR.string.fitness_hc_unavailable,
            FitnessR.string.fitness_get_hc,
            FitnessR.string.fitness_update_hc,
            FitnessR.string.fitness_off_title,
            FitnessR.string.fitness_view_steps,
        ).map(targetContext::getString)
        composeRule.waitUntil(WAIT_TIMEOUT_MS) {
            fitnessMarkers.any { label -> nodeExists(hasText(label)) }
        }
    }

    private fun waitUntilAppVisibleOnToday(label: String) {
        val verticalList = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        composeRule.waitUntil(WAIT_TIMEOUT_MS) {
            if (!nodeExists(verticalList)) return@waitUntil false
            runCatching {
                composeRule.onNode(verticalList).performScrollToNode(hasText(label))
                composeRule.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
        }
        composeRule.onNodeWithText(label).assertIsDisplayed()
    }

    private fun waitUntilNodeExists(matcher: SemanticsMatcher) {
        composeRule.waitUntil(WAIT_TIMEOUT_MS) { nodeExists(matcher) }
    }

    private fun nodeExists(matcher: SemanticsMatcher): Boolean =
        composeRule.onAllNodes(matcher, useUnmergedTree = false).fetchSemanticsNodes().isNotEmpty()

    private fun seedUsageSession() {
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val todayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val endMs = (now - ONE_SECOND_MS).coerceAtLeast(todayStart + ONE_SECOND_MS)
        val startMs = (endMs - SEED_DURATION_MS).coerceAtLeast(todayStart)

        runBlocking(Dispatchers.IO) {
            database.appDao().upsertMetadata(
                listOf(
                    AppEntity(
                        packageName = SEED_PACKAGE,
                        label = SEED_LABEL,
                        systemCategory = "PRODUCTIVITY",
                        isInstalled = true,
                        excludedByDefault = false,
                        firstSeenMillis = startMs,
                    ),
                ),
            )
            database.usageSessionDao().insertAll(
                listOf(
                    UsageSessionEntity(
                        packageName = SEED_PACKAGE,
                        startMillis = startMs,
                        endMillis = endMs,
                        dayEpoch = today.toEpochDay(),
                    ),
                ),
            )
        }
    }

    private fun setUsageAccess(allowed: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val pkg = instrumentation.targetContext.packageName
        val mode = if (allowed) "allow" else "deny"
        val pfd = instrumentation.uiAutomation.executeShellCommand("appops set $pkg GET_USAGE_STATS $mode")
        ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
    }

    private companion object {
        const val WAIT_TIMEOUT_MS = 5_000L
        const val ONE_SECOND_MS = 1_000L
        const val SEED_DURATION_MS = 25 * 60_000L
        const val SEED_PACKAGE = "com.example.seedapp"
        const val SEED_LABEL = "Example App"
    }
}
