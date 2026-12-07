package com.vkoukoutsas.taskmonium.feature.settings

import android.content.res.Resources
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.TrackingMode
import com.vkoukoutsas.taskmonium.core.model.TrackingPolicy
import com.vkoukoutsas.taskmonium.core.model.WorkOutcome
import com.vkoukoutsas.taskmonium.core.model.WorkerStatus
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

/** I18N-01: not-tracked apps and Diagnostics texts, in English and Greek. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsListTextsTest {
    private val res: Resources get() = RuntimeEnvironment.getApplication().resources
    private val day = LocalDate.of(2026, 12, 7).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    private val installed = TrackingPolicy("com.example.chat", TrackingMode.DAILY_TOTALS, day, label = "Chat")

    @Test
    fun `row text names the mode, the day and a missing app`() {
        assertThat(policyText(res, installed, ZoneOffset.UTC)).startsWith("Daily totals kept · since ")
        assertThat(policyText(res, installed, ZoneOffset.UTC)).doesNotContain("not installed")
        val gone = installed.copy(mode = TrackingMode.EXCLUDE, label = null)
        assertThat(policyText(res, gone, ZoneOffset.UTC)).endsWith("· not installed")
        assertThat(gone.displayName).isEqualTo("com.example.chat")
    }

    @Test
    fun `snackbar and worker texts`() {
        assertThat(notTrackedMessageText(res, NotTrackedMessage(NotTrackedMessage.Kind.ERASED, "Chat")))
            .isEqualTo("Chat's daily totals were deleted")
        assertThat(workerText(res, WorkerStatus("Usage copy"))).isEqualTo("Last run never: not run")
        val failed = WorkerStatus("Usage copy", 0, WorkOutcome.RETRY, lastFailureMillis = 0, lastError = "IOException")
        assertThat(workerText(res, failed)).contains("\nLast failure ")
    }

    @Test
    @Config(qualifiers = "el")
    fun `Greek texts`() {
        assertThat(policyText(res, installed, ZoneOffset.UTC)).startsWith("Κρατιούνται ημερήσια σύνολα · από ")
        assertThat(notTrackedMessageText(res, NotTrackedMessage(NotTrackedMessage.Kind.TRACKED_AGAIN, "Chat")))
            .isEqualTo("Το Chat καταγράφεται ξανά από τώρα")
    }
}
