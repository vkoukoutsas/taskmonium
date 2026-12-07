package com.vkoukoutsas.taskmonium.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.ZoneOffset

/** REV-15: diagnostics share text must never leak `ApplicationExitInfo.description` or exception messages. */
class DiagnosticsTest {
    @Test
    fun `toShareText omits ProcessExit description while keeping timestamp and reason`() {
        val secretDescription = "IllegalStateException: com.secret.bank SecretGoal"
        val report = DiagnosticsReport(
            generatedAtMillis = 1_700_000_000_000L,
            appVersion = "1.0.0",
            androidRelease = "17",
            sdkInt = 37,
            device = "Google Pixel 9",
            databaseSizeBytes = 2048L,
            standbyBucket = "Active",
            lastIngestedAtMillis = 1_700_000_000_000L,
            workers = emptyList(),
            exits = listOf(
                ProcessExit(
                    timeMillis = 1_700_000_000_000L,
                    reason = "crash",
                    description = secretDescription,
                ),
            ),
            crashes = emptyList(),
            copies = emptyList(),
        )

        val shared = report.toShareText(ZoneOffset.UTC)

        assertThat(shared).contains("2023-11-14 22:13 crash")
        assertThat(shared).doesNotContain(secretDescription)
        assertThat(shared).doesNotContain("com.secret.bank")
        assertThat(shared).doesNotContain("SecretGoal")
        assertThat(shared).doesNotContain("IllegalStateException")
    }
}
