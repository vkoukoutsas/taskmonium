package com.vkoukoutsas.taskmonium.core.work.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.vkoukoutsas.taskmonium.core.domain.LogFromNotificationUseCase
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Collections
import javax.inject.Inject

/**
 * CUS-09 (D4): the "Done" / "+1 glass" action of a personal reminder. Logs one step on-device and replaces the
 * reminder with "Logged. 6 of 8 glasses.". Each reminder logs at most once, even when the button is tapped twice
 * before the notification is replaced, and a done goal is never unchecked from here.
 */
@AndroidEntryPoint
class GoalLogReceiver : BroadcastReceiver() {

    @Inject lateinit var logFromNotification: LogFromNotificationUseCase

    @Inject lateinit var notifier: RuleNotifier

    @Suppress("ReturnCount") // ignore foreign, malformed and repeated taps
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_LOG) return
        val ruleId = intent.getLongExtra(EXTRA_RULE_ID, 0L)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        val token = intent.getStringExtra(EXTRA_TOKEN) ?: return
        if (ruleId <= 0L || !handled.add(token)) return
        val pending = goAsync()
        scope.launch {
            try {
                val texts = logFromNotification(ruleId)
                if (texts == null) {
                    notifier.cancel(notificationId)
                } else {
                    notifier.showLogged(notificationId, texts.first, texts.second)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_LOG = "com.vkoukoutsas.taskmonium.action.LOG_GOAL"
        const val EXTRA_RULE_ID = "ruleId"
        const val EXTRA_NOTIFICATION_ID = "notificationId"

        /** The reminder's sent key ("uid|remind|2026-12-01"): one log per reminder. */
        const val EXTRA_TOKEN = "token"

        private val handled: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
