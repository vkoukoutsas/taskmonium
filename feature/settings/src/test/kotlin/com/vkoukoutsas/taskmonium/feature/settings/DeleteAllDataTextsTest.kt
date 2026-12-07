package com.vkoukoutsas.taskmonium.feature.settings

import android.content.res.Resources
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** SEC-03 / D-3: "Delete all data" row, confirmation dialog, and failure texts in English and Greek. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeleteAllDataTextsTest {
    private val res: Resources get() = RuntimeEnvironment.getApplication().resources

    @Test
    fun `English texts describe permanent local wipe and external backups staying intact`() {
        assertThat(res.getString(R.string.settings_delete_all)).isEqualTo("Delete all data")
        assertThat(res.getString(R.string.settings_delete_all_title)).isEqualTo("Delete all data?")
        assertThat(res.getString(R.string.settings_delete_all_summary)).isNotEmpty()
        val body = res.getString(R.string.settings_delete_all_body)
        assertThat(body).contains("permanently deleted")
        assertThat(body).contains("Backups and exports you saved elsewhere are not touched")
        assertThat(res.getString(R.string.settings_delete_all_confirm)).isEqualTo("Delete everything")
        assertThat(backupMessageText(res, BackupMessage.Failed(null, R.string.settings_msg_delete_all_failed)))
            .isEqualTo("All data could not be deleted.")
    }

    @Test
    @Config(qualifiers = "el")
    fun `Greek texts exist and translate the wipe confirmation and error`() {
        assertThat(res.getString(R.string.settings_delete_all))
            .isEqualTo("Διαγραφή όλων των δεδομένων")
        assertThat(res.getString(R.string.settings_delete_all_title))
            .isEqualTo("Διαγραφή όλων των δεδομένων;")
        assertThat(res.getString(R.string.settings_delete_all_summary)).isNotEmpty()
        assertThat(res.getString(R.string.settings_delete_all_body)).contains("διαγράφονται οριστικά")
        assertThat(res.getString(R.string.settings_delete_all_confirm))
            .isEqualTo("Διαγραφή όλων")
        assertThat(backupMessageText(res, BackupMessage.Failed(null, R.string.settings_msg_delete_all_failed)))
            .isEqualTo("Δεν ήταν δυνατή η διαγραφή όλων των δεδομένων.")
    }
}
