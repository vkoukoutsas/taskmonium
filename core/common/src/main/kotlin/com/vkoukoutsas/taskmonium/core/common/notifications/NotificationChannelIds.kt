package com.vkoukoutsas.taskmonium.core.common.notifications

/**
 * The app's notification channels: created by `RuleNotifier` in core:work, linked from Settings › Notifications
 * (UX-19) so each one opens its Android channel page. Changing an ID creates a new channel and loses the user's
 * setting for the old one.
 */
object NotificationChannelIds {
    const val LIMITS = "limits"
    const val GOALS = "goal_reminders"
    const val FITNESS = "fitness_reminders"
    const val PERSONAL = "personal_reminders"

    /** ACH-04 (A7). */
    const val ACHIEVEMENTS = "achievements"
}
