package com.vkoukoutsas.taskmonium.feature.settings

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.ExportSummary
import org.junit.Test
import java.time.LocalDate

/** DATA-14: the result message after an export. */
class ExportMessageTest {
    @Test
    fun `names the size, sessions and days`() {
        val summary = ExportSummary(2_500_000, 12_345, LocalDate.of(2025, 3, 2), LocalDate.of(2026, 12, 7))
        assertThat(DataBackupViewModel.exportMessage(summary))
            .isEqualTo("Export saved (2.4 MB, 12345 sessions from 2025-03-02 to 2026-12-07)")
    }

    @Test
    fun `an empty history says so`() {
        assertThat(DataBackupViewModel.exportMessage(ExportSummary(900, 0, null, null)))
            .isEqualTo("Export saved (900 B, 0 sessions)")
    }
}
