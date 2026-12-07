package com.vkoukoutsas.taskmonium.core.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class IngestionCheckpointDataSourceTest {

    @get:Rule val tmp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob())

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun `REV-07 IOException when reading data recovers to empty preferences`() = runTest {
        val failingStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IOException("disk read error") }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                emptyPreferences()
        }
        val checkpoint = IngestionCheckpointDataSource(failingStore)

        assertThat(checkpoint.lastIngestedAt.first()).isNull()
        assertThat(checkpoint.lastIngestedAtNow()).isNull()
        assertThat(checkpoint.protectedUntilNow()).isNull()
    }

    @Test
    fun `REV-07 non-IOException when reading data is rethrown`() = runTest {
        val failingStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IllegalStateException("unexpected failure") }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                emptyPreferences()
        }
        val checkpoint = IngestionCheckpointDataSource(failingStore)

        try {
            checkpoint.lastIngestedAt.first()
            fail("Expected IllegalStateException")
        } catch (expected: IllegalStateException) {
            assertThat(expected.message).isEqualTo("unexpected failure")
        }

        try {
            checkpoint.protectedUntilNow()
            fail("Expected IllegalStateException")
        } catch (expected: IllegalStateException) {
            assertThat(expected.message).isEqualTo("unexpected failure")
        }
    }

    @Test
    fun `recordSuccess updates timestamp and only advances protectedUntil floor`() = runTest {
        val store = PreferenceDataStoreFactory.create(scope = scope) { tmp.newFile("ingestion.preferences_pb") }
        val checkpoint = IngestionCheckpointDataSource(store)

        checkpoint.recordSuccess(1_000L, protectedUntil = 500L)
        assertThat(checkpoint.lastIngestedAtNow()).isEqualTo(1_000L)
        assertThat(checkpoint.protectedUntilNow()).isEqualTo(500L)

        checkpoint.recordSuccess(2_000L, protectedUntil = 300L)
        assertThat(checkpoint.lastIngestedAtNow()).isEqualTo(2_000L)
        assertThat(checkpoint.protectedUntilNow()).isEqualTo(500L)

        checkpoint.recordSuccess(3_000L, protectedUntil = null)
        assertThat(checkpoint.lastIngestedAtNow()).isEqualTo(3_000L)
        assertThat(checkpoint.protectedUntilNow()).isEqualTo(500L)

        checkpoint.recordSuccess(4_000L, protectedUntil = 800L)
        assertThat(checkpoint.lastIngestedAtNow()).isEqualTo(4_000L)
        assertThat(checkpoint.protectedUntilNow()).isEqualTo(800L)

        checkpoint.clear()
        assertThat(checkpoint.lastIngestedAtNow()).isNull()
        assertThat(checkpoint.protectedUntilNow()).isNull()
    }
}
