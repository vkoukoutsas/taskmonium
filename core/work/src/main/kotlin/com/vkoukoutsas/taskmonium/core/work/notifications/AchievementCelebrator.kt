package com.vkoukoutsas.taskmonium.core.work.notifications

import com.vkoukoutsas.taskmonium.core.data.repository.AchievementRepository
import javax.inject.Inject

/**
 * ACH-04 (A7): after a background run, notifies what was earned and not celebrated yet, then marks it celebrated.
 * Without notification permission it stays uncelebrated and Goals shows it when opened (A-ACH-10).
 */
class AchievementCelebrator @Inject constructor(
    private val achievements: AchievementRepository,
    private val notifier: AchievementNotifier,
) {
    suspend operator fun invoke() {
        val pending = achievements.uncelebrated()
        if (pending.isNotEmpty() && notifier.post(pending)) achievements.markCelebrated(pending.map { it.uid })
    }
}
