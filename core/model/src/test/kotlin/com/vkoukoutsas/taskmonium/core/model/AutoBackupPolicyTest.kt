package com.vkoukoutsas.taskmonium.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate

class AutoBackupPolicyTest {
    private val day = Duration.ofDays(1).toMillis()
    private val hour = Duration.ofHours(1).toMillis()
    private val now = 1_800_000_000_000L

    @Test
    fun `first copy is due at once`() {
        assertTrue(AutoBackupPolicy.isDue(lastBackupAt = null, now = now))
    }

    @Test
    fun `next copy is due a week later, with half a day of slack for the daily check`() {
        assertFalse(AutoBackupPolicy.isDue(now - 6 * day, now))
        assertFalse(AutoBackupPolicy.isDue(now - 6 * day - 11 * hour, now))
        assertTrue(AutoBackupPolicy.isDue(now - 6 * day - 12 * hour, now))
        assertTrue(AutoBackupPolicy.isDue(now - 8 * day, now))
    }

    @Test
    fun `a last copy in the future (clock changed) makes a copy due`() {
        assertTrue(AutoBackupPolicy.isDue(now + day, now))
    }

    @Test
    fun `file name carries the day`() {
        assertEquals("taskmonium-auto-2026-12-06.db", AutoBackupPolicy.fileName(LocalDate.of(2026, 12, 6)))
    }

    @Test
    fun `keeps the newest four automatic copies and never touches other files`() {
        val names = listOf(
            "taskmonium-auto-2026-11-01.db",
            "taskmonium-auto-2026-12-06.db",
            "taskmonium-auto-2026-11-08.db",
            "taskmonium-backup-2026-10-01.db",
            "taskmonium-auto-2026-11-29.db",
            "taskmonium-auto-2026-11-15.db",
            "taskmonium-auto-2026-11-22.db",
            "taskmonium-auto-2026-10-25 (1).db",
            "notes.txt",
        )
        assertEquals(
            listOf("taskmonium-auto-2026-11-08.db", "taskmonium-auto-2026-11-01.db"),
            AutoBackupPolicy.toDelete(names),
        )
    }

    @Test
    fun `database copies and exports are kept four each`() {
        val days = listOf("2026-11-01", "2026-11-08", "2026-11-15", "2026-11-22", "2026-11-29")
        val names = days.map { "taskmonium-auto-$it.db" } + days.drop(1).map { "taskmonium-auto-$it.zip" }
        assertEquals(listOf("taskmonium-auto-2026-11-01.db"), AutoBackupPolicy.toDelete(names))
        assertEquals("taskmonium-auto-2026-12-07.zip", AutoBackupPolicy.exportFileName(LocalDate.of(2026, 12, 7)))
    }

    @Test
    fun `nothing to delete while there are at most four`() {
        assertEquals(emptyList<String>(), AutoBackupPolicy.toDelete(listOf("taskmonium-auto-2026-12-06.db")))
    }

    @Test
    fun `status is on when a folder is set`() {
        assertFalse(AutoBackupStatus().enabled)
        assertTrue(AutoBackupStatus(folderName = "Backups").enabled)
    }
}
