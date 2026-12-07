package com.vkoukoutsas.taskmonium.core.work.tile

import android.service.quicksettings.Tile
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.log.AppLog
import com.vkoukoutsas.taskmonium.core.common.log.LogLevel
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.GoalEntryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRuleRepository
import com.vkoukoutsas.taskmonium.core.domain.EvaluateCustomGoalsUseCase
import com.vkoukoutsas.taskmonium.core.domain.GoalTileUseCase
import com.vkoukoutsas.taskmonium.core.domain.LogCustomGoalUseCase
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.GoalEntry
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * REV-12 / SEC-08: Quick Settings tile masks personal goals while locked, gates taps behind unlockAndRun,
 * and survives coroutine failures without crashing the process.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GoalTileServiceTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 2)
    private val time = object : TimeSource {
        override fun nowMillis() = today.atTime(MORNING_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
        override fun zone(): ZoneId = this@GoalTileServiceTest.zone
    }

    private val baseRules = TestUsageRuleRepository()
    private val baseEntries = TestGoalEntryRepository()
    private val userData = TestUserDataRepository()
    private val loggedErrors = mutableListOf<Pair<String, Throwable?>>()
    private val uncaughtExceptions = mutableListOf<Throwable>()

    private var rulesOverride: (() -> Flow<List<UsageRule>>)? = null
    private var onEntryLog: (() -> Unit)? = null

    private val rulesRepo: UsageRuleRepository = object : UsageRuleRepository by baseRules {
        override fun observeRules(): Flow<List<UsageRule>> = rulesOverride?.invoke() ?: baseRules.observeRules()
    }

    private val entriesRepo: GoalEntryRepository = object : GoalEntryRepository by baseEntries {
        override suspend fun log(
            ruleUid: String,
            day: LocalDate,
            amount: Int,
            loggedAtMillis: Long,
            note: String?,
        ): GoalEntry {
            onEntryLog?.invoke()
            return baseEntries.log(ruleUid, day, amount, loggedAtMillis, note)
        }
    }

    private lateinit var service: GoalTileService

    @Before
    fun setUp() {
        AppLog.install { level, tag, _, error ->
            if (level == LogLevel.ERROR) loggedErrors += tag to error
        }
        service = createService(
            scope = CoroutineScope(
                SupervisorJob() + mainDispatcherRule.testDispatcher + CoroutineExceptionHandler { _, t ->
                    uncaughtExceptions += t
                },
            ),
            io = mainDispatcherRule.testDispatcher,
        )
    }

    @After
    fun tearDown() {
        AppLog.install { _, _, _, _ -> }
    }

    @Test
    fun `when locked, onStartListening masks personal goal text in English`() = runTest {
        baseRules.saveRule(vitamin("Take medication"))
        shadowOf(service).setLocked(true)

        service.onStartListening()

        val tile = service.qsTile
        assertThat(tile.state).isEqualTo(Tile.STATE_INACTIVE)
        assertThat(tile.label.toString()).isEqualTo("Personal goal")
        assertThat(tile.subtitle.toString()).isEqualTo("Unlock to log")
        assertThat(tile.label.toString()).doesNotContain("medication")
        assertThat(tile.subtitle.toString()).doesNotContain("medication")
    }

    @Test
    @Config(qualifiers = "el")
    fun `when locked, onStartListening masks personal goal text in Greek`() = runTest {
        baseRules.saveRule(vitamin("Take medication"))
        shadowOf(service).setLocked(true)

        service.onStartListening()

        val tile = service.qsTile
        assertThat(tile.state).isEqualTo(Tile.STATE_INACTIVE)
        assertThat(tile.label.toString()).isEqualTo("Προσωπικός στόχος")
        assertThat(tile.subtitle.toString()).isEqualTo("Ξεκλειδώστε για καταγραφή")
        assertThat(tile.label.toString()).doesNotContain("medication")
    }

    @Test
    fun `when unlocked, onStartListening shows personal goal text and re-masks when locked`() = runTest {
        baseRules.saveRule(vitamin("Vitamin D"))
        shadowOf(service).setLocked(false)

        service.onStartListening()

        val tile = service.qsTile
        assertThat(tile.state).isEqualTo(Tile.STATE_ACTIVE)
        assertThat(tile.label.toString()).isEqualTo("Vitamin D")
        assertThat(tile.subtitle.toString()).isEqualTo("Not done yet")

        shadowOf(service).setLocked(true)
        service.onStartListening()

        assertThat(tile.state).isEqualTo(Tile.STATE_INACTIVE)
        assertThat(tile.label.toString()).isEqualTo("Personal goal")
        assertThat(tile.subtitle.toString()).isEqualTo("Unlock to log")
    }

    @Test
    fun `when unlocked with no running goals, onStartListening shows unavailable tile`() {
        shadowOf(service).setLocked(false)

        service.onStartListening()

        val tile = service.qsTile
        assertThat(tile.state).isEqualTo(Tile.STATE_UNAVAILABLE)
        assertThat(tile.label.toString()).isEqualTo("Log goal")
        assertThat(tile.subtitle.toString()).isEqualTo("No personal goal today")
    }

    @Test
    fun `if device locks while tile refresh is in flight, tile update masks personal text`() {
        val scheduler = mainDispatcherRule.testDispatcher.scheduler
        val dispatcher = StandardTestDispatcher(scheduler)
        val gate = CompletableDeferred<List<UsageRule>>()
        service = createService(CoroutineScope(SupervisorJob() + dispatcher), dispatcher)
        rulesOverride = { flow { emit(gate.await()) } }
        shadowOf(service).setLocked(false)

        service.onStartListening()
        scheduler.runCurrent()

        shadowOf(service).setLocked(true)
        gate.complete(listOf(vitamin("Private therapy").copy(id = 1L, uid = "uid-1")))
        scheduler.advanceUntilIdle()

        val tile = service.qsTile
        assertThat(tile.state).isEqualTo(Tile.STATE_INACTIVE)
        assertThat(tile.label.toString()).isEqualTo("Personal goal")
        assertThat(tile.subtitle.toString()).isEqualTo("Unlock to log")
    }

    @Test
    fun `when unlocked, onClick logs one step and refreshes tile`() = runTest {
        baseRules.saveRule(water())
        shadowOf(service).setLocked(false)

        service.onClick()

        assertThat(baseEntries.current()).hasSize(1)
        assertThat(baseEntries.current().single().amount).isEqualTo(WATER_STEP)
        val tile = service.qsTile
        assertThat(tile.state).isEqualTo(Tile.STATE_ACTIVE)
        assertThat(tile.label.toString()).isEqualTo("Water")
        assertThat(tile.subtitle.toString()).isEqualTo("2 of 8 glasses")
    }

    @Test
    fun `when locked, onClick defers logging through unlockAndRun so locked device cannot log`() = runTest {
        baseRules.saveRule(vitamin("Vitamin D"))
        var lockedWhenLogged: Boolean? = null
        onEntryLog = { lockedWhenLogged = service.isLocked }
        shadowOf(service).setLocked(true)

        service.onClick()

        assertThat(service.isLocked).isFalse()
        assertThat(lockedWhenLogged).isFalse()
        assertThat(baseEntries.current()).hasSize(1)
        val tile = service.qsTile
        assertThat(tile.state).isEqualTo(Tile.STATE_INACTIVE)
        assertThat(tile.label.toString()).isEqualTo("Vitamin D")
        assertThat(tile.subtitle.toString()).isEqualTo("Done")
    }

    @Test
    fun `onStartListening and onClick survive non-fatal exceptions and log via AppLog`() {
        val boom = IllegalStateException("database failed")
        rulesOverride = { flow { throw boom } }
        shadowOf(service).setLocked(false)

        service.onStartListening()
        service.onClick()

        assertThat(uncaughtExceptions).isEmpty()
        assertThat(loggedErrors).hasSize(2)
        // Coroutine debug mode may log a stack-trace-recovered copy of the exception, with the original as its cause.
        loggedErrors.forEach { (_, error) ->
            assertThat(generateSequence(error) { it.cause }.any { it === boom }).isTrue()
        }
    }

    @Test
    fun `onStartListening and onClick rethrow CancellationException without logging error`() {
        val scheduler = mainDispatcherRule.testDispatcher.scheduler
        val dispatcher = StandardTestDispatcher(scheduler)
        val parentJob = SupervisorJob()
        service = createService(CoroutineScope(parentJob + dispatcher), dispatcher)
        rulesOverride = { flow { throw CancellationException("panel closed") } }
        shadowOf(service).setLocked(false)

        service.onStartListening()
        val refreshJob = parentJob.children.single()
        scheduler.advanceUntilIdle()

        service.onClick()
        val clickJob = parentJob.children.single()
        scheduler.advanceUntilIdle()

        assertThat(refreshJob.isCancelled).isTrue()
        assertThat(clickJob.isCancelled).isTrue()
        assertThat(loggedErrors).isEmpty()
        assertThat(uncaughtExceptions).isEmpty()
    }

    private fun createService(scope: CoroutineScope, io: CoroutineDispatcher): GoalTileService =
        Robolectric.buildService(GoalTileService::class.java).get().apply {
            goalTile = GoalTileUseCase(
                EvaluateCustomGoalsUseCase(entriesRepo, rulesRepo, userData),
                LogCustomGoalUseCase(entriesRepo, rulesRepo, userData, time),
                time,
            )
            this.scope = scope
            this.io = io
        }

    private fun vitamin(name: String) = UsageRule(
        id = 0L,
        target = RuleTarget.Custom(icon = "💊"),
        type = RuleType.MIN_GOAL,
        amount = 1,
        targetLabel = name,
    )

    private fun water() = UsageRule(
        id = 0L,
        target = RuleTarget.Custom(CustomKind.AMOUNT, unit = "glasses", step = WATER_STEP),
        type = RuleType.MIN_GOAL,
        amount = WATER_TARGET,
        targetLabel = "Water",
    )

    private companion object {
        const val WATER_STEP = 2
        const val WATER_TARGET = 8
        const val MORNING_HOUR = 9
    }
}
