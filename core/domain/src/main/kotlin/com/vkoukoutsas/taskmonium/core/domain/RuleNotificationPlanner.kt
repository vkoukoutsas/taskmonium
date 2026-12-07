package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.model.Durations
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.formatAmount
import com.vkoukoutsas.taskmonium.core.model.quickLabel
import com.vkoukoutsas.taskmonium.core.model.windowPhrase
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.random.Random

enum class RuleNotificationKind {
    /** A limit reached 80 % (once per window). */
    LIMIT_WARNING,

    /** A limit reached 100 % (once per window). */
    LIMIT_REACHED,

    /** A goal not met yet, at a random time of day (once per day). */
    GOAL_REMINDER,

    /** FIT-14: a fitness goal was reached (once per window, if the user wants it). */
    GOAL_REACHED,
}

/** A phone notification to post. [keys] are recorded as sent; the first identifies it. */
data class RuleNotification(
    val ruleId: Long,
    val kind: RuleNotificationKind,
    val title: String,
    val text: String,
    val keys: List<String>,
    /** Which area it belongs to: decides the channel and which Goals tab a tap opens. */
    val domain: TrackingDomain = TrackingDomain.SCREEN_TIME,
    /** CUS-09: label of the "log it" action button ("Done", "+1 glass"); null = no button. */
    val quickAction: String? = null,
) {
    /** One slot per rule and kind: a newer notification of the same kind replaces the older one. */
    val notificationId: Int get() = (ruleId * RuleNotificationKind.entries.size + kind.ordinal).toInt()
}

/**
 * GOAL-06 / FIT-14: decides which phone notifications are due, from today's rule progress. Pure, so the rules are unit
 * tested.
 *  - **Limits** (type LIMIT; "Stay under" stays silent): once at 80 % and once at 100 % per window (day, week, month,
 *    dates). If both are crossed between two checks, only "limit reached" is posted.
 *  - **Goals** (type MIN_GOAL) not met yet: one reminder a day, at a random time between [REMINDER_FROM] and
 *    [REMINDER_UNTIL] that is fixed per rule and day. A check that runs late still sends it until [LATEST_SEND].
 *    The text differs for a goal not started in its window and one in progress. Fitness goals use the same window
 *    (decided 2026-11-30) with their own texts ([FitnessNotificationTexts]).
 *  - **Reached** fitness goals: one "Goal reached" per window when `celebrateFitness` is on.
 *  - **Custom goals** (CUS-08) remind only when the user turned it on: once a day at the chosen time (sent until an
 *    hour later) or at the shared random time. A one-off goal with a due day reminds the day before and on it, then
 *    once "overdue". "Stay under" custom goals stay silent. Each carries a "log it" action (CUS-09).
 *  - **Combined goals** (CMB-05): one reminder at the shared random time while neither part is met ("5,000 steps or a
 *    ride today"). C7: the reminders of goals that are parts of an enabled combined goal are muted ([mutedParts]);
 *    limit alerts and "Goal reached" are not reminders and stay.
 * Paused rules, other weekdays and dates outside a custom window send nothing.
 */
@Suppress("TooManyFunctions") // one function per kind of notification
object RuleNotificationPlanner {
    val REMINDER_FROM: LocalTime = LocalTime.of(10, 30)
    val REMINDER_UNTIL: LocalTime = LocalTime.of(18, 30)

    /** Background checks can be delayed by the system; a reminder that is due still goes out until then. */
    val LATEST_SEND: LocalTime = LocalTime.of(19, 30)

    fun plan(
        items: List<RuleProgressItem>,
        now: LocalDateTime,
        sent: Set<String>,
        celebrateFitness: Boolean = false,
        muted: Set<String> = mutedParts(items),
    ): List<RuleNotification> = items.mapNotNull { item ->
        val progress = item.progress
        when {
            progress.window == null -> null

            progress.rule.domain == TrackingDomain.COMBINED -> combinedReminder(item, now, sent)

            // C7: a part of an enabled combined goal reminds through the combined goal only.
            progress.rule.uid in muted && progress.rule.type == RuleType.MIN_GOAL &&
                progress.status != RuleStatus.REACHED -> null

            progress.rule.domain == TrackingDomain.CUSTOM -> customReminder(item, now, sent)

            progress.status == RuleStatus.REACHED -> if (celebrateFitness) celebration(item, sent) else null

            progress.status !in ACTIVE -> null

            progress.rule.type == RuleType.LIMIT -> limitNotification(item, sent)

            progress.rule.type == RuleType.MIN_GOAL -> reminder(item, now, sent)

            else -> null
        }
    }

    /** C7: uids of the goals that are parts of an enabled, not archived combined goal among [items]. */
    fun mutedParts(items: List<RuleProgressItem>): Set<String> = items
        .filter { it.rule.enabled && !it.rule.isArchived }
        .flatMap { (it.rule.target as? RuleTarget.Combined)?.partUids.orEmpty() }
        .toSet()

    /** The day's reminder time for a rule: random, but the same on every check of that day. */
    fun reminderTime(ruleUid: String, date: LocalDate): LocalTime {
        val span = Duration.between(REMINDER_FROM, REMINDER_UNTIL).toMinutes()
        return REMINDER_FROM.plusMinutes(Random(seed(ruleUid, date)).nextLong(span + 1))
    }

    private fun limitNotification(item: RuleProgressItem, sent: Set<String>): RuleNotification? {
        val progress = item.progress
        val rule = progress.rule
        val windowStart = progress.window?.first ?: return null
        val warnKey = "${rule.uid}|warn|$windowStart"
        val overKey = "${rule.uid}|over|$windowStart"
        val name = item.target.name
        val window = rule.period.windowPhrase()
        val used = rule.formatAmount(progress.used)
        val limit = rule.formatAmount(progress.targetAmount)
        return when {
            progress.status == RuleStatus.EXCEEDED && overKey !in sent -> RuleNotification(
                ruleId = rule.id,
                kind = RuleNotificationKind.LIMIT_REACHED,
                title = "Limit reached: $name",
                text = "$used used $window. Your limit is $limit.",
                keys = listOf(overKey, warnKey),
            )

            progress.status == RuleStatus.WARNING && warnKey !in sent && overKey !in sent -> RuleNotification(
                ruleId = rule.id,
                kind = RuleNotificationKind.LIMIT_WARNING,
                title = "$name: $used of $limit $window",
                text = "${rule.formatAmount(progress.remaining)} left before your limit.",
                keys = listOf(warnKey),
            )

            else -> null
        }
    }

    /** FIT-14: "Goal reached" once per window, fitness goals only (screen-time goals are seen in the app). */
    private fun celebration(item: RuleProgressItem, sent: Set<String>): RuleNotification? {
        val rule = item.rule
        val key = "${rule.uid}|reached|${item.progress.window?.first}"
        val fitnessGoal = rule.domain == TrackingDomain.FITNESS && rule.type == RuleType.MIN_GOAL
        return if (fitnessGoal && key !in sent) {
            val (title, text) = FitnessNotificationTexts.reached(item)
            RuleNotification(rule.id, RuleNotificationKind.GOAL_REACHED, title, text, listOf(key), rule.domain)
        } else {
            null
        }
    }

    private fun reminder(item: RuleProgressItem, now: LocalDateTime, sent: Set<String>): RuleNotification? {
        val progress = item.progress
        val rule = progress.rule
        val today = now.toLocalDate()
        val key = "${rule.uid}|remind|$today"
        val due = !now.toLocalTime().isBefore(reminderTime(rule.uid, today)) && now.toLocalTime().isBefore(LATEST_SEND)
        if (progress.status != RuleStatus.ON_TRACK || key in sent || !due) return null
        val random = Random(seed(rule.uid, today) + 1)
        val (title, text) = when {
            rule.domain == TrackingDomain.FITNESS -> FitnessNotificationTexts.reminder(item, random)
            progress.used <= 0 -> notStarted(item, random)
            else -> inProgress(item, random)
        }
        return RuleNotification(rule.id, RuleNotificationKind.GOAL_REMINDER, title, text, listOf(key), rule.domain)
    }

    private fun notStarted(item: RuleProgressItem, random: Random): Pair<String, String> {
        val progress = item.progress
        val name = item.target.name
        val goal = Durations.format(progress.targetAmount)
        val motivation = NOT_STARTED.random(random)
        return if (progress.rule.period == RulePeriod.Daily) {
            "Time for $name" to "You haven't started $name today. Your goal is $goal. $motivation"
        } else {
            "Time for $name" to
                "No $name yet ${progress.rule.period.windowPhrase()}. Goal: $goal, ${pace(progress)}. $motivation"
        }
    }

    private fun inProgress(item: RuleProgressItem, random: Random): Pair<String, String> {
        val progress = item.progress
        val name = item.target.name
        val used = Durations.format(progress.used)
        val goal = Durations.format(progress.targetAmount)
        val left = Durations.format(progress.remaining)
        val motivation = IN_PROGRESS.random(random)
        return if (progress.rule.period == RulePeriod.Daily) {
            "$name: $used of $goal" to "Only $left left to reach today's goal. $motivation"
        } else {
            "$name ${progress.rule.period.windowPhrase()}: $used of $goal" to
                "Only $left left, ${pace(progress)}. $motivation"
        }
    }

    /** CMB-05: "5,000 steps or a ride today", with the closest part's progress, while neither part is met. */
    private fun combinedReminder(item: RuleProgressItem, now: LocalDateTime, sent: Set<String>): RuleNotification? {
        val rule = item.rule
        val today = now.toLocalDate()
        val key = "${rule.uid}|remind|$today"
        val due = !now.toLocalTime().isBefore(reminderTime(rule.uid, today)) && now.toLocalTime().isBefore(LATEST_SEND)
        val pending = item.progress.status == RuleStatus.ON_TRACK && rule.type == RuleType.MIN_GOAL
        if (!pending || key in sent || !due) return null
        val (title, text) = CombinedNotificationTexts.reminder(item)
        return RuleNotification(rule.id, RuleNotificationKind.GOAL_REMINDER, title, text, listOf(key), rule.domain)
    }

    /** CUS-08: a custom goal's reminder, or its one "overdue" notice. */
    @Suppress("ReturnCount") // each reason not to remind is an early return
    private fun customReminder(item: RuleProgressItem, now: LocalDateTime, sent: Set<String>): RuleNotification? {
        val rule = item.rule
        val target = rule.target as? RuleTarget.Custom ?: return null
        val minute = rule.reminderMinute ?: return null
        val today = now.toLocalDate()
        if (rule.type != RuleType.MIN_GOAL || !isReminderDue(rule.uid, minute, now)) return null
        val due = (rule.period as? RulePeriod.Once)?.due
        val (key, texts) = when (item.progress.status) {
            RuleStatus.OVERDUE -> "${rule.uid}|overdue|$due" to CustomNotificationTexts.overdue(item)

            // A one-off with a due day: only the day before and on the day.
            RuleStatus.ON_TRACK -> if (due != null && today.isBefore(due.minusDays(1))) {
                return null
            } else {
                "${rule.uid}|remind|$today" to CustomNotificationTexts.reminder(item, today)
            }

            else -> return null
        }
        if (key in sent) return null
        return RuleNotification(
            ruleId = rule.id,
            kind = RuleNotificationKind.GOAL_REMINDER,
            title = texts.first,
            text = texts.second,
            keys = listOf(key),
            domain = TrackingDomain.CUSTOM,
            quickAction = target.quickLabel(),
        )
    }

    /** From the chosen minute until an hour later, or the shared random time until [LATEST_SEND]. */
    private fun isReminderDue(uid: String, minute: Int, now: LocalDateTime): Boolean {
        val from = if (minute == UsageRule.REMINDER_ANY_TIME) {
            reminderTime(uid, now.toLocalDate())
        } else {
            LocalTime.of(minute / MINUTES_PER_HOUR, minute % MINUTES_PER_HOUR)
        }
        val until = if (minute == UsageRule.REMINDER_ANY_TIME) {
            LATEST_SEND
        } else {
            from.plusHours(1).takeIf { it.isAfter(from) } ?: LocalTime.MAX
        }
        val time = now.toLocalTime()
        return !time.isBefore(from) && time.isBefore(until)
    }

    private const val MINUTES_PER_HOUR = 60

    /** "about 1h 05m a day for 4 days" (or "about 9,000 steps a day…"), or "and today is the last day". */
    internal fun pace(progress: RuleProgress): String = if (progress.daysLeft > 1) {
        "about ${progress.rule.formatAmount(progress.perDayToGo)} a day for ${progress.daysLeft} days"
    } else {
        "and today is the last day"
    }

    private fun seed(uid: String, date: LocalDate): Int = "$uid|$date".hashCode()

    private val ACTIVE = setOf(RuleStatus.ON_TRACK, RuleStatus.WARNING, RuleStatus.EXCEEDED)

    private val NOT_STARTED = listOf(
        "A few minutes now make it easier later.",
        "Start small: ten minutes count.",
        "Today is a good day to begin.",
        "The first minutes are the hardest. Go!",
    )

    internal val IN_PROGRESS = listOf(
        "You've got this!",
        "Nice progress, keep going.",
        "You're well on your way.",
        "A little more and it's done.",
    )
}
