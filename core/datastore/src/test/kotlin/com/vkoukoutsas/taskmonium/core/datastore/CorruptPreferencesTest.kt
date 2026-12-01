package com.vkoukoutsas.taskmonium.core.datastore

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.datastore.di.resilientPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** RES-03: a damaged preferences file reads as empty and can be written again, instead of throwing forever. */
class CorruptPreferencesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `a garbage file reads as empty and is replaced on the next write`() = runTest {
        val file = tmp.newFile("user_prefs.preferences_pb")
        file.writeBytes(byteArrayOf(0x0A, 0x7F, 0x13, 0x00, 0x42, 0x55, 0x1F))
        val store = resilientPreferences(CoroutineScope(SupervisorJob())) { file }
        val key = stringPreferencesKey("theme")

        assertThat(store.data.first().asMap()).isEmpty()

        store.edit { it[key] = "dark" }
        assertThat(store.data.first()[key]).isEqualTo("dark")
    }

    @Test
    fun `a damaged ingestion file reads as no checkpoint, which the ingestor treats as untrusted`() = runTest {
        val file = tmp.newFile("ingestion.preferences_pb")
        file.writeText("not a protobuf")
        val checkpoint = IngestionCheckpointDataSource(resilientPreferences(CoroutineScope(SupervisorJob())) { file })

        assertThat(checkpoint.lastIngestedAt.first()).isNull()
    }
}
