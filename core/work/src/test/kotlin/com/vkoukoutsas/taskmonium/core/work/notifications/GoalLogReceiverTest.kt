package com.vkoukoutsas.taskmonium.core.work.notifications

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.log.AppLog
import com.vkoukoutsas.taskmonium.core.common.log.LogLevel
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.GoalEntryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.NotificationLogRepository
import com.vkoukoutsas.taskmonium.core.domain.EvaluateCustomGoalsUseCase
import com.vkoukoutsas.taskmonium.core.domain.LogCustomGoalUseCase
import com.vkoukoutsas.taskmonium.core.domain.LogFromNotificationUseCase
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.GoalEntry
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestNotificationLogRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import com.vkoukoutsas.taskmonium.core.work.R
import dagger.hilt.internal.GeneratedComponentManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.CoroutineContext

/**
 * REV-12: GoalLogReceiver survives receiver/coroutine failures, preserves cancellation, cleans up PendingResult,
 * guards rapid double-taps, and allows retry when a transient error occurs before token persistence.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = TestGoalLogApplication::class)
class GoalLogReceiverTest {

    private val app = ApplicationProvider.getApplicationContext<TestGoalLogApplication>()
    private val notificationManager = app.getSystemService(NotificationManager::class.java)
    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 7)
    private val time = object : TimeSource {
        override fun nowMillis() = today.atTime(MORNING_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
        override fun zone(): ZoneId = this@GoalLogReceiverTest.zone
    }

    private val rules = TestUsageRuleRepository()
    private val baseEntries = TestGoalEntryRepository()
    private val baseNotificationLog = TestNotificationLogRepository()
    private val userData = TestUserDataRepository()
    private val loggedErrors = mutableListOf<Pair<String, Throwable?>>()
    private val uncaughtExceptions = mutableListOf<Throwable>()

    private var sentKeysFailure: (() -> Throwable)? = null
    private var logEntryFailure: (() -> Throwable)? = null

    private val notificationLog = object : NotificationLogRepository {
        override suspend fun sentKeys(): Set<String> {
            sentKeysFailure?.let { throw it() }
            return baseNotificationLog.sentKeys()
        }

        override suspend fun markSent(keys: Collection<String>, today: LocalDate) {
            baseNotificationLog.markSent(keys, today)
        }
    }

    private val entries = object : GoalEntryRepository by baseEntries {
        override suspend fun log(
            ruleUid: String,
            day: LocalDate,
            amount: Int,
            loggedAtMillis: Long,
            note: String?,
        ): GoalEntry {
            logEntryFailure?.let { throw it() }
            return baseEntries.log(ruleUid, day, amount, loggedAtMillis, note)
        }
    }

    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val parentJob = SupervisorJob()
    private val testScope = CoroutineScope(
        parentJob + dispatcher + CoroutineExceptionHandler { _, t -> uncaughtExceptions += t },
    )
    private val receiver = GoalLogReceiver()

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        AppLog.install { level, tag, _, error ->
            if (level == LogLevel.ERROR) loggedErrors += tag to error
        }
        app.injector = GoalLogReceiver_GeneratedInjector { target ->
            target.logFromNotification = LogFromNotificationUseCase(
                LogCustomGoalUseCase(entries, rules, userData, time),
                EvaluateCustomGoalsUseCase(entries, rules, userData),
                notificationLog,
                time,
            )
            target.notifier = RuleNotifier(app)
            target.scope = testScope
            target.io = dispatcher
        }
        ContextCompat.registerReceiver(
            app,
            receiver,
            IntentFilter(GoalLogReceiver.ACTION_LOG),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    @After
    fun tearDown() {
        AppLog.install { _, _, _, _ -> }
        runCatching { app.unregisterReceiver(receiver) }
    }

    @Test
    fun `valid action logs once, replaces notification, and ignores duplicate taps`() = runTest(dispatcher) {
        val waterId = rules.saveRule(water())
        val intent = logIntent(waterId, NOTIFICATION_ID_HAPPY, "tok-happy")

        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(shadowOf(receiver).wentAsync()).isTrue()
        val firstPending = shadowOf(receiver).originalPendingResult

        // Second tap while the first coroutine is still in flight must be ignored.
        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
        assertThat(shadowOf(firstPending).future.isDone).isFalse()

        scheduler.advanceUntilIdle()

        assertThat(shadowOf(firstPending).future.isDone).isTrue()
        assertThat(baseEntries.current()).hasSize(1)
        assertThat(baseEntries.current().single().amount).isEqualTo(WATER_STEP)
        assertThat(baseNotificationLog.sent).contains("tok-happy|logged")
        val posted = shadowOf(notificationManager).getNotification(NOTIFICATION_ID_HAPPY)
        assertThat(posted.extras.getString(NotificationCompat.EXTRA_TITLE)).isEqualTo("Water")
        assertThat(posted.extras.getString(NotificationCompat.EXTRA_TEXT)).isEqualTo("Logged. 2 of 8 glasses.")

        // Tap after completion is also ignored.
        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
        scheduler.advanceUntilIdle()
        assertThat(baseEntries.current()).hasSize(1)
    }

    @Test
    fun `transient failure before persistence logs error, finishes broadcast, and retries`() = runTest(dispatcher) {
        val waterId = rules.saveRule(water())
        val boom = IllegalStateException("datastore unavailable")
        sentKeysFailure = { boom }
        val intent = logIntent(waterId, NOTIFICATION_ID_TRANSIENT, "tok-transient")

        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
        val firstPending = shadowOf(receiver).originalPendingResult
        scheduler.advanceUntilIdle()

        assertThat(shadowOf(firstPending).future.isDone).isTrue()
        assertThat(uncaughtExceptions).isEmpty()
        assertThat(loggedErrors.map { it.second }).containsExactly(boom)
        assertThat(baseEntries.current()).isEmpty()
        assertThat(baseNotificationLog.sent).isEmpty()

        // Retry with the exact same token after transient failure clears.
        sentKeysFailure = null
        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
        val retryPending = shadowOf(receiver).originalPendingResult
        scheduler.advanceUntilIdle()

        assertThat(shadowOf(retryPending).future.isDone).isTrue()
        assertThat(baseEntries.current()).hasSize(1)
        assertThat(baseNotificationLog.sent).contains("tok-transient|logged")
        val posted = shadowOf(notificationManager).getNotification(NOTIFICATION_ID_TRANSIENT)
        assertThat(posted.extras.getString(NotificationCompat.EXTRA_TEXT)).isEqualTo("Logged. 2 of 8 glasses.")
    }

    @Test
    fun `failure after token persistence does not double-log on retry`() = runTest(dispatcher) {
        val waterId = rules.saveRule(water())
        val boom = IllegalStateException("write failed")
        logEntryFailure = { boom }
        val intent = logIntent(waterId, NOTIFICATION_ID_AFTER_PERSIST, "tok-after-persist")

        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
        scheduler.advanceUntilIdle()

        assertThat(loggedErrors.map { it.second }).containsExactly(boom)
        assertThat(baseNotificationLog.sent).contains("tok-after-persist|logged")
        assertThat(baseEntries.current()).isEmpty()

        // Retry observes the persisted handled token and skips logging.
        logEntryFailure = null
        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
        scheduler.advanceUntilIdle()

        assertThat(baseEntries.current()).isEmpty()
    }

    @Test
    fun `already-handled token in persistence is ignored without logging`() = runTest(dispatcher) {
        val waterId = rules.saveRule(water())
        baseNotificationLog.sent += "tok-already|logged"

        app.sendBroadcast(logIntent(waterId, NOTIFICATION_ID_ALREADY, "tok-already"))
        shadowOf(Looper.getMainLooper()).idle()
        val pending = shadowOf(receiver).originalPendingResult
        scheduler.advanceUntilIdle()

        assertThat(shadowOf(pending).future.isDone).isTrue()
        assertThat(baseEntries.current()).isEmpty()
    }

    @Test
    fun `missing rule cancels existing notification`() = runTest(dispatcher) {
        val notification = NotificationCompat.Builder(app, RuleNotifier.CHANNEL_PERSONAL)
            .setSmallIcon(R.drawable.ic_notification_goal)
            .setContentTitle("Water")
            .build()
        RuleNotifier(app).ensureChannels()
        notificationManager.notify(NOTIFICATION_ID_MISSING_RULE, notification)

        app.sendBroadcast(logIntent(MISSING_RULE_ID, NOTIFICATION_ID_MISSING_RULE, "tok-missing-rule"))
        shadowOf(Looper.getMainLooper()).idle()
        scheduler.advanceUntilIdle()

        assertThat(shadowOf(notificationManager).getNotification(NOTIFICATION_ID_MISSING_RULE)).isNull()
    }

    @Test
    fun `CancellationException is rethrown without logging error and remains retryable`() = runTest(dispatcher) {
        val waterId = rules.saveRule(water())
        sentKeysFailure = { CancellationException("cancelled") }
        val intent = logIntent(waterId, NOTIFICATION_ID_CANCEL, "tok-cancel")

        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
        val launched = parentJob.children.single()
        val firstPending = shadowOf(receiver).originalPendingResult
        scheduler.advanceUntilIdle()

        assertThat(launched.isCancelled).isTrue()
        assertThat(shadowOf(firstPending).future.isDone).isTrue()
        assertThat(loggedErrors).isEmpty()
        assertThat(uncaughtExceptions).isEmpty()

        sentKeysFailure = null
        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
        scheduler.advanceUntilIdle()

        assertThat(baseEntries.current()).hasSize(1)
    }

    @Test
    fun `job cancelled before execution releases in-flight token and finishes broadcast`() = runTest(dispatcher) {
        val waterId = rules.saveRule(water())
        val intent = logIntent(waterId, NOTIFICATION_ID_PRE_CANCEL, "tok-pre-cancel")

        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
        val firstPending = shadowOf(receiver).originalPendingResult

        testScope.cancel()
        scheduler.advanceUntilIdle()

        assertThat(shadowOf(firstPending).future.isDone).isTrue()
        assertThat(baseEntries.current()).isEmpty()

        // Replace scope with an active one; the token must have been released so retry succeeds.
        receiver.scope = CoroutineScope(SupervisorJob() + dispatcher)
        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
        scheduler.advanceUntilIdle()

        assertThat(baseEntries.current()).hasSize(1)
    }

    @Test
    fun `dispatcher failure in onReceive is caught, logged, and cleans up broadcast`() = runTest(dispatcher) {
        val waterId = rules.saveRule(water())
        val dispatchError = IllegalStateException("dispatcher rejected")
        val failingDispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                throw dispatchError
            }
        }
        val intent = logIntent(waterId, NOTIFICATION_ID_DISPATCH_FAIL, "tok-dispatch-fail")

        // Prime Hilt injection on first call via testScope/dispatcher, then swap io to failingDispatcher.
        app.sendBroadcast(logIntent(waterId, NOTIFICATION_ID_DISPATCH_FAIL, "tok-prime"))
        shadowOf(Looper.getMainLooper()).idle()
        scheduler.advanceUntilIdle()

        receiver.io = failingDispatcher
        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
        val failedPending = shadowOf(receiver).originalPendingResult

        assertThat(shadowOf(failedPending).future.isDone).isTrue()
        assertThat(loggedErrors.map { it.second }).containsExactly(dispatchError)

        receiver.io = dispatcher
        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
        scheduler.advanceUntilIdle()

        assertThat(baseEntries.current()).hasSize(2) // tok-prime + tok-dispatch-fail
    }

    @Test
    fun `foreign, invalid, and throwing intents are handled without crashing`() {
        receiver.onReceive(app, Intent("com.example.OTHER"))
        receiver.onReceive(app, Intent(GoalLogReceiver.ACTION_LOG).putExtra(GoalLogReceiver.EXTRA_RULE_ID, 1L))
        receiver.onReceive(
            app,
            Intent(GoalLogReceiver.ACTION_LOG)
                .putExtra(GoalLogReceiver.EXTRA_RULE_ID, 0L)
                .putExtra(GoalLogReceiver.EXTRA_TOKEN, "tok-invalid"),
        )
        val brokenIntent = object : Intent(GoalLogReceiver.ACTION_LOG) {
            override fun getStringExtra(name: String?): String? = throw IllegalStateException("corrupt bundle")
        }
        receiver.onReceive(app, brokenIntent)

        assertThat(baseEntries.current()).isEmpty()
        assertThat(loggedErrors).hasSize(1)
    }

    private fun logIntent(ruleId: Long, notificationId: Int, token: String): Intent =
        Intent(GoalLogReceiver.ACTION_LOG)
            .setPackage(app.packageName)
            .putExtra(GoalLogReceiver.EXTRA_RULE_ID, ruleId)
            .putExtra(GoalLogReceiver.EXTRA_NOTIFICATION_ID, notificationId)
            .putExtra(GoalLogReceiver.EXTRA_TOKEN, token)

    private fun water() = UsageRule(
        id = 0L,
        target = RuleTarget.Custom(CustomKind.AMOUNT, unit = "glasses", step = WATER_STEP),
        type = RuleType.MIN_GOAL,
        amount = WATER_TARGET,
        targetLabel = "Water",
    )

    private companion object {
        const val WATER_STEP = 2
        const val WATER_TARGET = 8L
        const val MORNING_HOUR = 9
        const val MISSING_RULE_ID = 999L
        const val NOTIFICATION_ID_HAPPY = 101
        const val NOTIFICATION_ID_TRANSIENT = 102
        const val NOTIFICATION_ID_AFTER_PERSIST = 103
        const val NOTIFICATION_ID_ALREADY = 104
        const val NOTIFICATION_ID_MISSING_RULE = 105
        const val NOTIFICATION_ID_CANCEL = 106
        const val NOTIFICATION_ID_PRE_CANCEL = 107
        const val NOTIFICATION_ID_DISPATCH_FAIL = 108
    }
}

class TestGoalLogApplication : Application(), GeneratedComponentManager<Any> {
    var injector: GoalLogReceiver_GeneratedInjector? = null

    override fun generatedComponent(): Any = checkNotNull(injector) { "Test injector not configured" }
}
