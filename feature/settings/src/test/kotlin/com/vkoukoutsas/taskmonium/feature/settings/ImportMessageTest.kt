package com.vkoukoutsas.taskmonium.feature.settings

import android.content.res.Resources
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.ImportCounts
import com.vkoukoutsas.taskmonium.core.model.ImportSource
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** DATA-08 / DATA-14: the preview and the result message of an import. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ImportMessageTest {
    private val res: Resources get() = RuntimeEnvironment.getApplication().resources

    @Test
    fun `the result names what was added`() {
        val counts = ImportCounts(sessionsAdded = 1_200, categoriesAdded = 1, goalsAdded = 2, entriesAdded = 1)
        assertThat(importMessage(res, counts))
            .isEqualTo("Imported 1200 sessions, 1 category, 2 goals, 1 log entry")
    }

    @Test
    fun `replaced sessions of another phone are mentioned, and a second import says nothing is new`() {
        assertThat(importMessage(res, ImportCounts(sessionsAdded = 3, sessionsRemoved = 2)))
            .isEqualTo("Imported 3 sessions, 2 older sessions replaced")
        assertThat(importMessage(res, ImportCounts(sessionsSkipped = 500, goalsSkipped = 3)))
            .isEqualTo("Nothing new: everything in this file is already here")
    }

    @Test
    fun `the preview lists what is added and kept, and what another phone's data means`() {
        val counts = ImportCounts(sessionsAdded = 10, sessionsSkipped = 4, categoriesKept = 2, goalsSkipped = 1)
        val text = importPreviewText(res, counts, ImportSource.OTHER_PHONE)
        assertThat(text).contains("Screen time: adds 10 sessions (4 already here)")
        assertThat(text).contains("Categories: 0 new, 2 kept as they are here")
        assertThat(text).contains("screens show this phone only for now")
        assertThat(importPreviewText(res, counts, ImportSource.THIS_PHONE))
            .contains("Only days before your history here")
    }

    @Test
    @Config(qualifiers = "el")
    fun `Greek messages use plurals`() {
        assertThat(importMessage(res, ImportCounts(sessionsAdded = 1, goalsAdded = 2)))
            .isEqualTo("Εισήχθησαν 1 συνεδρία, 2 στόχους")
        assertThat(backupMessageText(res, BackupMessage.CopySaved)).isEqualTo("Το αντίγραφο αποθηκεύτηκε")
        assertThat(backupMessageText(res, BackupMessage.Failed(null, R.string.settings_msg_nothing_changed)))
            .isEqualTo("Δεν άλλαξε τίποτα.")
    }
}
