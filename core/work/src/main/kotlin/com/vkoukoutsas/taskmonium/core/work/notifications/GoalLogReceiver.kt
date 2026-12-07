package com.vkoukoutsas.taskmonium.core.work.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.vkoukoutsas.taskmonium.core.common.dispatchers.AppDispatchers
import com.vkoukoutsas.taskmonium.core.common.dispatchers.ApplicationScope
import com.vkoukoutsas.taskmonium.core.common.dispatchers.Dispatcher
import com.vkoukoutsas.taskmonium.core.common.log.AppLog
import com.vkoukoutsas.taskmonium.core.domain.LogFromNotificationUseCase
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject

/**
 * CUS-09 (D4): the "Done" / "+1 glass" action of a personal reminder. Logs one step on-device and replaces the
 * reminder with "Logged. 6 of 8 glasses.". Each reminder logs at most once, even when the button is tapped twice
 * before the notification is replaced, and a done goal is never unchecked from here.
 *
 * REV-12: receiver and coroutine failures are caught and logged via [AppLog] (cancellation is rethrown), and a
 * reminder token is marked handled in memory only after persistence succeeds so transient failures stay retryable.
 */
@AndroidEntryPoint
class GoalLogReceiver : BroadcastReceiver() {

    @Inject lateinit var logFromNotification: LogFromNotificationUseCase

    @Inject lateinit var notifier: RuleNotifier

    @Inject @ApplicationScope
    lateinit var scope: CoroutineScope

    @Inject
    @Dispatcher(AppDispatchers.IO)
    lateinit var io: CoroutineDispatcher

    @Suppress("ReturnCount", "TooGenericExceptionCaught") // ignore foreign/malformed/repeated taps; never crash
    override fun onReceive(context: Context, intent: Intent) {
        val pending = AtomicReference<PendingResult?>(null)
        var acquiredToken: String? = null
        try {
            if (intent.action != ACTION_LOG) return
            val ruleId = intent.getLongExtra(EXTRA_RULE_ID, 0L)
            val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
            val token = intent.getStringExtra(EXTRA_TOKEN) ?: return
            // Guard concurrent taps in memory until the token is persisted (ARCH-08, REV-12).
            if (ruleId <= 0L || !tryAcquire(token)) return
            acquiredToken = token
            pending.set(goAsync())
            launchLog(ruleId, notificationId, token, pending)
        } catch (e: CancellationException) {
            acquiredToken?.let(::release)
            pending.getAndSet(null)?.finish()
            throw e
        } catch (e: Exception) {
            acquiredToken?.let(::release)
            pending.getAndSet(null)?.finish()
            AppLog.e(TAG, "Failed to handle goal notification action", e)
        }
    }

    @Suppress("TooGenericExceptionCaught") // receiver runs on an app-scoped coroutine; never crash the process
    private fun launchLog(
        ruleId: Long,
        notificationId: Int,
        token: String,
        pending: AtomicReference<PendingResult?>,
    ) {
        val job = scope.launch(io) {
            try {
                handleLog(ruleId, notificationId, token)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "Failed to log goal from notification", e)
            } finally {
                release(token)
                pending.getAndSet(null)?.finish()
            }
        }
        job.invokeOnCompletion {
            release(token)
            pending.getAndSet(null)?.finish()
        }
    }

    private suspend fun handleLog(ruleId: Long, notificationId: Int, token: String) {
        if (logFromNotification.isHandled(token)) {
            markHandled(token)
            return
        }
        val texts = logFromNotification(ruleId, token)
        markHandled(token)
        if (texts == null) {
            notifier.cancel(notificationId)
        } else {
            notifier.showLogged(notificationId, texts.first, texts.second)
        }
    }

    companion object {
        const val ACTION_LOG = "com.vkoukoutsas.taskmonium.action.LOG_GOAL"
        const val EXTRA_RULE_ID = "ruleId"
        const val EXTRA_NOTIFICATION_ID = "notificationId"

        /** The reminder's sent key ("uid|remind|2026-12-01"): one log per reminder. */
        const val EXTRA_TOKEN = "token"

        private const val TAG = "GoalLog"
        private val tokenLock = Any()
        private val handled = mutableSetOf<String>()
        private val inFlight = mutableSetOf<String>()

        private fun tryAcquire(token: String): Boolean = synchronized(tokenLock) {
            token !in handled && inFlight.add(token)
        }

        private fun markHandled(token: String) {
            synchronized(tokenLock) {
                handled.add(token)
            }
        }

        private fun release(token: String) {
            synchronized(tokenLock) {
                inFlight.remove(token)
            }
        }
    }
}
