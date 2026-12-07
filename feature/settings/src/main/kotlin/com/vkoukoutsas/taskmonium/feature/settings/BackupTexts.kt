package com.vkoukoutsas.taskmonium.feature.settings

import android.content.res.Resources
import androidx.annotation.PluralsRes
import com.vkoukoutsas.taskmonium.core.model.AutoBackupOutcome
import com.vkoukoutsas.taskmonium.core.model.AutoBackupPolicy
import com.vkoukoutsas.taskmonium.core.model.AutoBackupStatus
import com.vkoukoutsas.taskmonium.core.model.ExportSummary
import com.vkoukoutsas.taskmonium.core.model.ImportCounts
import com.vkoukoutsas.taskmonium.core.model.ImportSource
import com.vkoukoutsas.taskmonium.core.model.formatBytes

/** I18N-01: the words of Data & backup, from string resources. */
internal fun Resources.count(@PluralsRes id: Int, count: Int): String = getQuantityString(id, count, count)

/** The snackbar text of a [BackupMessage]. */
internal fun backupMessageText(res: Resources, message: BackupMessage): String = when (message) {
    is BackupMessage.Failed -> message.detail ?: res.getString(message.fallback)
    is BackupMessage.BackupSaved -> res.getString(R.string.settings_msg_backup_saved, formatBytes(message.bytes))
    BackupMessage.CopySaved -> res.getString(R.string.settings_msg_copy_saved)
    is BackupMessage.Exported -> exportMessage(res, message.summary)
    is BackupMessage.Imported -> importMessage(res, message.counts)
    is BackupMessage.AutoBackup -> autoBackupMessage(res, message.outcome)
}

/** The snackbar after an export: size and how many sessions over which days. */
internal fun exportMessage(res: Resources, summary: ExportSummary): String {
    val size = formatBytes(summary.bytes)
    val sessions = res.count(R.plurals.settings_sessions, summary.sessionCount)
    val first = summary.firstDay
    val last = summary.lastDay
    return when {
        first == null || last == null -> res.getString(R.string.settings_msg_export_saved, size, sessions)
        first == last -> res.getString(R.string.settings_msg_export_saved_day, size, sessions, "$first")
        else -> res.getString(R.string.settings_msg_export_saved_range, size, sessions, "$first", "$last")
    }
}

/** The snackbar after an import: what was added; what this phone already had is not news. */
internal fun importMessage(res: Resources, counts: ImportCounts): String {
    if (counts.addsNothing) return res.getString(R.string.settings_msg_nothing_new)
    val parts = listOfNotNull(
        counts.sessionsAdded.takeIf { it > 0 }?.let { res.count(R.plurals.settings_sessions, it) },
        counts.categoriesAdded.takeIf { it > 0 }?.let { res.count(R.plurals.settings_categories, it) },
        counts.goalsAdded.takeIf { it > 0 }?.let { res.count(R.plurals.settings_goals, it) },
        counts.entriesAdded.takeIf { it > 0 }?.let { res.count(R.plurals.settings_log_entries, it) },
        counts.appsAdded.takeIf { it > 0 }?.let { res.count(R.plurals.settings_apps, it) },
    )
    val added = parts.joinToString(", ").ifEmpty { res.getString(R.string.settings_msg_imported_changes) }
    val removed = counts.sessionsRemoved
    return if (removed > 0) {
        val older = res.count(R.plurals.settings_older_sessions, removed)
        res.getString(R.string.settings_msg_imported_replaced, added, older)
    } else {
        res.getString(R.string.settings_msg_imported, added)
    }
}

/** The snackbar after choosing a folder or turning automatic backup off. */
internal fun autoBackupMessage(res: Resources, outcome: AutoBackupOutcome): String = when (outcome) {
    AutoBackupOutcome.Off -> res.getString(R.string.settings_msg_auto_off)
    AutoBackupOutcome.NotDue -> res.getString(R.string.settings_msg_auto_on)
    is AutoBackupOutcome.Saved -> res.getString(R.string.settings_msg_auto_saved, formatBytes(outcome.sizeBytes))
    is AutoBackupOutcome.Failed -> res.getString(R.string.settings_msg_auto_failed, outcome.reason)
}

/** What the weekly-backup row says; [time] formats a moment. */
internal fun autoBackupText(res: Resources, status: AutoBackupStatus, time: (Long) -> String): String {
    val folder = status.folderName ?: return res.getString(R.string.settings_auto_off, AutoBackupPolicy.KEEP)
    val last = status.lastBackupAt?.let { res.getString(R.string.settings_auto_last, time(it)) }
        ?: res.getString(R.string.settings_auto_no_copy)
    val text = res.getString(R.string.settings_auto_on, folder, last, AutoBackupPolicy.KEEP)
    return if (status.lastFailed) res.getString(R.string.settings_auto_failed, text) else text
}

/** The preview's list of what an import adds and keeps. */
internal fun importPreviewText(res: Resources, counts: ImportCounts, source: ImportSource): String {
    if (counts.addsNothing) return res.getString(R.string.settings_preview_nothing_new)
    val lines = buildList {
        val sessions = res.count(R.plurals.settings_sessions, counts.sessionsAdded)
        add(
            if (counts.sessionsSkipped > 0) {
                res.getString(R.string.settings_preview_sessions_skipped, sessions, counts.sessionsSkipped)
            } else {
                res.getString(R.string.settings_preview_sessions, sessions)
            },
        )
        if (counts.sessionsRemoved > 0) {
            val older = res.count(R.plurals.settings_older_sessions, counts.sessionsRemoved)
            add(res.getString(R.string.settings_preview_replaces, older))
        }
        add(res.getString(R.string.settings_preview_categories, counts.categoriesAdded, counts.categoriesKept))
        add(res.getString(R.string.settings_preview_goals, counts.goalsAdded, counts.goalsSkipped))
        add(res.count(R.plurals.settings_preview_entries, counts.entriesAdded))
    }
    val note = when (source) {
        ImportSource.THIS_PHONE -> res.getString(R.string.settings_preview_this_phone)
        ImportSource.OTHER_PHONE -> res.getString(R.string.settings_preview_other_phone)
    }
    return lines.joinToString("\n") + "\n\n" + note
}
