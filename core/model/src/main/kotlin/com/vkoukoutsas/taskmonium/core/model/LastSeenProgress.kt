package com.vkoukoutsas.taskmonium.core.model

import java.time.LocalDate

/**
 * GOAL-17: what the hero ring showed when the Goals tab was last left: the rule, the start of its window and the
 * amount used then. The next visit highlights what was added since, within the same window.
 */
data class LastSeenProgress(val ruleUid: String, val windowStart: LocalDate?, val used: Long) {
    /** The amount added since, or null when it isn't the same rule and window or nothing was added. */
    fun gainOf(progress: RuleProgress): Long? {
        if (progress.rule.uid != ruleUid || progress.window?.first != windowStart) return null
        return (progress.used - used).takeIf { it > 0 }
    }

    companion object {
        fun of(progress: RuleProgress) = LastSeenProgress(progress.rule.uid, progress.window?.first, progress.used)
    }
}
