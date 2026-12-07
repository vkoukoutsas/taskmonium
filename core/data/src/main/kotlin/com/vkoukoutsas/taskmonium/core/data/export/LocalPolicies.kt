package com.vkoukoutsas.taskmonium.core.data.export

import com.vkoukoutsas.taskmonium.core.database.dao.PrivacyDao
import com.vkoukoutsas.taskmonium.core.database.entity.RetainedDailyTotalEntity
import com.vkoukoutsas.taskmonium.core.database.entity.TrackingPolicyEntity
import com.vkoukoutsas.taskmonium.core.portability.ExportArchive
import com.vkoukoutsas.taskmonium.core.portability.SessionRow

/**
 * DNT-09: this phone's tracking policies applied to an archive, so an import never revives what the user stopped
 * tracking and an export only carries what is still permitted (ADR-0014):
 * - apps with kept daily totals or excluded: no sessions, no app row, no app goals (with their results);
 * - tracked again: no session that started before the cutoff;
 * - excluded: no kept daily totals either.
 */
internal class LocalPolicies(policies: List<TrackingPolicyEntity>) {
    private val notTracked = policies.filter { it.mode != PrivacyDao.TRACKED }.mapTo(HashSet()) { it.packageName }
    private val excluded = policies.filter { it.mode == PrivacyDao.EXCLUDE }.mapTo(HashSet()) { it.packageName }
    private val trackedSince = policies.filter { it.mode == PrivacyDao.TRACKED }
        .associate { it.packageName to it.effectiveMs }

    val isEmpty: Boolean = policies.isEmpty()

    fun allowsDetail(packageName: String, startMs: Long): Boolean =
        packageName !in notTracked && startMs >= (trackedSince[packageName] ?: Long.MIN_VALUE)

    fun allowsTotals(packageName: String): Boolean = packageName !in excluded

    fun allowsSession(row: SessionRow): Boolean = allowsDetail(row.packageName, row.startMs)

    fun totals(rows: List<RetainedDailyTotalEntity>): List<RetainedDailyTotalEntity> =
        rows.filter { allowsTotals(it.packageName) }

    /** What of [archive] this phone may store. */
    fun apply(archive: ExportArchive): ExportArchive {
        if (isEmpty) return archive
        val dropped = archive.rules
            .filter { it.target.type == APP && it.target.packageName in notTracked }
            .mapTo(HashSet()) { it.uid }
        return archive.copy(
            apps = archive.apps.filter { it.packageName !in notTracked },
            rules = archive.rules.filter { it.uid !in dropped }.map { rule ->
                if (rule.parts.any { it in dropped }) {
                    rule.copy(parts = rule.parts - dropped, enabled = false)
                } else {
                    rule
                }
            },
            sessions = archive.sessions.filter(::allowsSession),
            goalEntries = archive.goalEntries.filter { it.ruleUid !in dropped },
            ruleResults = archive.ruleResults.filter { it.ruleUid !in dropped },
            achievements = archive.achievements.filter { it.ruleUid == null || it.ruleUid !in dropped },
            goalGroups = archive.goalGroups.map { it.copy(ruleUids = it.ruleUids - dropped) },
            untrackedDaily = archive.untrackedDaily.filter { allowsTotals(it.packageName) },
        )
    }

    private companion object {
        const val APP = "APP"
    }
}
