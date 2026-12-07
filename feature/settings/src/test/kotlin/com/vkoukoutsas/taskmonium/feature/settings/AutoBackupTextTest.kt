package com.vkoukoutsas.taskmonium.feature.settings

import android.content.res.Resources
import com.vkoukoutsas.taskmonium.core.model.AutoBackupOutcome
import com.vkoukoutsas.taskmonium.core.model.AutoBackupStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** D-2: what Data & backup says about the weekly copy. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AutoBackupTextTest {
    private val res: Resources get() = RuntimeEnvironment.getApplication().resources

    private val time: (Long) -> String = { "T$it" }

    @Test
    fun `off explains what choosing a folder does`() {
        val text = autoBackupText(res, AutoBackupStatus(), time)
        assertTrue(text, text.startsWith("Off. Choose a folder"))
        assertTrue(text, "a backup and an export are saved there every week and the last 4 of each are kept" in text)
    }

    @Test
    fun `on names the folder and the last copy`() {
        assertEquals(
            "To \"Backups\" · no copy yet · keeps 4",
            autoBackupText(res, AutoBackupStatus(folderName = "Backups"), time),
        )
        assertEquals(
            "To \"Backups\" · last T5 · keeps 4",
            autoBackupText(res, AutoBackupStatus(folderName = "Backups", lastBackupAt = 5), time),
        )
    }

    @Test
    fun `a failed try asks to choose the folder again`() {
        val status = AutoBackupStatus(folderName = "Backups", lastBackupAt = 5, lastFailed = true)
        val text = autoBackupText(res, status, time)
        assertTrue(text, text.endsWith("The last try failed; tap to choose the folder again."))
    }

    @Test
    fun `choosing a folder reports the first copy or why it failed`() {
        assertEquals(
            "Weekly backup is on. First copy saved (1 KB)",
            autoBackupMessage(res, AutoBackupOutcome.Saved("taskmonium-auto-2026-12-06.db", 1024)),
        )
        assertEquals(
            "The folder is set, but the first copy failed: disk full",
            autoBackupMessage(res, AutoBackupOutcome.Failed("disk full")),
        )
        assertTrue(autoBackupMessage(res, AutoBackupOutcome.Off).startsWith("Automatic backup is off"))
    }
}
