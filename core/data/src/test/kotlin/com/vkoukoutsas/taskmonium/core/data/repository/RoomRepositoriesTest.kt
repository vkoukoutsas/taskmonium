package com.vkoukoutsas.taskmonium.core.data.repository

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.TaskmoniumDatabase
import com.vkoukoutsas.taskmonium.core.datastore.GoalResultsDataSource
import com.vkoukoutsas.taskmonium.core.datastore.GoalSeenDataSource
import com.vkoukoutsas.taskmonium.core.datastore.UserPreferencesDataSource
import com.vkoukoutsas.taskmonium.core.model.Achievement
import com.vkoukoutsas.taskmonium.core.model.AchievementKind
import com.vkoukoutsas.taskmonium.core.model.AchievementScope
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.GoalGroup
import com.vkoukoutsas.taskmonium.core.model.ResultSource
import com.vkoukoutsas.taskmonium.core.model.ResultStatus
import com.vkoukoutsas.taskmonium.core.model.ResultUnit
import com.vkoukoutsas.taskmonium.core.model.RuleResult
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.ThemeMode
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate

/** INFRA-08: the Room-backed repositories against a real in-memory database (the fakes never run the SQL). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class RoomRepositoriesTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var db: TaskmoniumDatabase
    private val scope = CoroutineScope(SupervisorJob())
    private val dataStore by lazy {
        PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("p.preferences_pb") }
    }
    private val day = LocalDate.of(2026, 12, 1)

    @Before
    fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, TaskmoniumDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun close() = db.close()

    private suspend fun rejected(block: suspend () -> Unit) {
        val failure = runCatching { block() }.exceptionOrNull()
        assertThat(failure).isInstanceOf(IllegalArgumentException::class.java)
    }

    private fun result(uid: String, offset: Long, status: ResultStatus, unit: ResultUnit = ResultUnit.PERIOD) =
        RuleResult(
            ruleUid = uid,
            unit = unit,
            window = DateWindow(day.plusDays(offset), day.plusDays(offset)),
            status = status,
            amount = 5,
            target = 10,
            metByPartUid = "part",
            definition = "{}",
            source = ResultSource.FINAL,
            computedAtMs = 1,
        )

    @Test
    fun `results are stored once, the cursor only moves forward and recalculation replaces them`() = runTest {
        val repository = DefaultRuleResultRepository(db.ruleResultDao(), GoalResultsDataSource(dataStore))
        assertThat(repository.finalThroughDay.first()).isNull()

        val first = listOf(result("a", 0, ResultStatus.MET), result("a", 1, ResultStatus.NOT_MET))
        repository.store(first, day.plusDays(1))
        repository.store(listOf(result("a", 0, ResultStatus.NOT_MET)), day) // kept as it was; cursor stays
        assertThat(repository.finalThroughDay.first()).isEqualTo(day.plusDays(1))
        assertThat(repository.all().map { it.status }).containsExactly(ResultStatus.MET, ResultStatus.NOT_MET)

        val window = DateWindow(day, day.plusDays(5))
        assertThat(repository.observe("a", ResultUnit.PERIOD, window).first()).hasSize(2)
        assertThat(repository.observeEnding(ResultUnit.PERIOD, window).first()).hasSize(2)
        assertThat(repository.observeEnding(ResultUnit.DAY, window).first()).isEmpty()

        repository.storeRecalculated(
            listOf(result("a", 0, ResultStatus.OVER)),
            setOf("a"),
            fromDay = day,
            throughDay = day.plusDays(1),
        )
        assertThat(repository.all().map { it.status }).containsExactly(ResultStatus.OVER)

        repository.startRecalculation()
        assertThat(repository.recalculating.first()).isTrue()
        assertThat(repository.finalThroughDay.first()).isNull()
        repository.finishRecalculation()
        assertThat(repository.recalculating.first()).isFalse()
        repository.store(emptyList(), day)
        repository.resetCursor()
        assertThat(repository.finalThroughDay.first()).isNull()
    }

    @Test
    fun `a result written by a newer app version is skipped`() = runTest {
        val repository = DefaultRuleResultRepository(db.ruleResultDao(), GoalResultsDataSource(dataStore))
        val newer = result("a", 0, ResultStatus.MET).toEntity().copy(status = "FROM_THE_FUTURE")
        db.ruleResultDao().insertNew(listOf(newer, result("a", 1, ResultStatus.MET).toEntity()))
        assertThat(repository.all()).hasSize(1)
    }

    private fun achievement(threshold: Int) = Achievement(
        kind = AchievementKind.STREAK,
        scope = AchievementScope.RULE,
        threshold = threshold,
        earnedDay = day,
        source = ResultSource.FINAL,
        ruleUid = "rule",
        ruleName = "Walk",
    )

    @Test
    fun `achievements are only added, then celebrated once`() = runTest {
        val repository = DefaultAchievementRepository(db.achievementDao())
        assertThat(repository.addNew(emptyList(), 5)).isEmpty()

        val first = repository.addNew(listOf(achievement(3), achievement(7)), earnedAtMs = 100)
        assertThat(first).hasSize(2)
        assertThat(first.all { it.uid.isNotBlank() && it.earnedAtMs == 100L }).isTrue()
        // The same achievements again are not new.
        assertThat(repository.addNew(listOf(achievement(3)), earnedAtMs = 200)).isEmpty()
        assertThat(repository.observeAll().first()).hasSize(2)

        assertThat(repository.uncelebrated()).hasSize(2)
        repository.markCelebrated(emptyList())
        repository.markCelebrated(first.map { it.uid })
        assertThat(repository.uncelebrated()).isEmpty()
        assertThat(repository.observeAll().first().all { it.celebrated }).isTrue()
    }

    @Test
    fun `goal entries sum per goal, the latest can be removed and a day set to a total`() = runTest {
        val repository = DefaultGoalEntryRepository(db.goalEntryDao())
        val window = DateWindow(day, day.plusDays(6))
        rejected { repository.log("g", day, 0, 1) }

        repository.log("g", day, 2, loggedAtMillis = 1, note = "morning")
        repository.log("g", day.plusDays(2), 3, loggedAtMillis = 2)
        assertThat(repository.observeTotals(window).first().getValue("g").total).isEqualTo(5)
        assertThat(repository.observeTotals(window).first().getValue("g").lastDay).isEqualTo(day.plusDays(2))
        assertThat(repository.observeEntries("g", window).first().map { it.amount }).containsExactly(3, 2).inOrder()
        assertThat(repository.countEntries("g")).isEqualTo(2)

        assertThat(repository.removeLatest("g", window)?.amount).isEqualTo(3)
        assertThat(repository.removeLatest("none", window)).isNull()

        repository.setDayTotal("g", day, 9, loggedAtMillis = 3)
        assertThat(repository.observeEntries("g", window).first().map { it.amount }).containsExactly(9)
        repository.setDayTotal("g", day, 0, loggedAtMillis = 4)
        assertThat(repository.countEntries("g")).isEqualTo(0)
        rejected { repository.setDayTotal("g", day, -1, 1) }

        val entry = repository.log("g", day, 1, loggedAtMillis = 5)
        repository.delete(entry.uid)
        assertThat(repository.countEntries("g")).isEqualTo(0)
    }

    @Test
    fun `goal groups keep exactly their goals and leave with a deleted goal`() = runTest {
        val rules = DefaultUsageRuleRepository(db.usageRuleDao(), UserPreferencesDataSource(dataStore))
        val id = rules.saveRule(
            UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60, activeDays = DayOfWeek.entries.toSet()),
        )
        val ruleUid = rules.observeRule(id).first()!!.uid
        val repository = DefaultGoalGroupRepository(db.goalGroupDao())

        rejected { repository.save(GoalGroup("", "  "), 1) }
        val uid = repository.save(GoalGroup("", " Health ", icon = " ", ruleUids = setOf(ruleUid)), nowMillis = 50)
        val group = repository.observeGroups().first().single()
        assertThat(group.name).isEqualTo("Health")
        assertThat(group.icon).isNull()
        assertThat(group.ruleUids).containsExactly(ruleUid)
        assertThat(group.createdAtMs).isEqualTo(50)

        repository.save(group.copy(name = "Body", ruleUids = emptySet()), nowMillis = 99)
        val edited = repository.observeGroups().first().single()
        assertThat(edited.uid).isEqualTo(uid)
        assertThat(edited.ruleUids).isEmpty()
        assertThat(edited.createdAtMs).isEqualTo(50)

        repository.delete(uid)
        assertThat(repository.observeGroups().first()).isEmpty()
    }

    @Test
    fun `user data repository passes the settings through`() = runTest {
        val repository = DefaultUserDataRepository(UserPreferencesDataSource(dataStore), GoalSeenDataSource(dataStore))
        repository.setThemeMode(ThemeMode.DARK)
        repository.setDynamicColor(false)
        repository.setOnboardingCompleted()
        repository.setFitnessEnabled(true)
        repository.setCelebrateGoals(false)
        assertThat(repository.notificationPermissionAsked.first()).isFalse()
        repository.setNotificationPermissionAsked()
        assertThat(repository.notificationPermissionAsked.first()).isTrue()
        assertThat(repository.lastSeenHero.first()).isNull()

        val preferences = repository.userPreferences.first()
        assertThat(preferences.themeMode).isEqualTo(ThemeMode.DARK)
        assertThat(preferences.fitnessEnabled).isTrue()
        assertThat(preferences.celebrateGoals).isFalse()
    }
}
