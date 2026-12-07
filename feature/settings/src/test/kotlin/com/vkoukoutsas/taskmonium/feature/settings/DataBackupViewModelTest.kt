package com.vkoukoutsas.taskmonium.feature.settings

import android.net.Uri
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.data.export.ExportRepository
import com.vkoukoutsas.taskmonium.core.data.export.ImportRepository
import com.vkoukoutsas.taskmonium.core.data.repository.AutoBackupRepository
import com.vkoukoutsas.taskmonium.core.data.repository.DatabaseBackupRepository
import com.vkoukoutsas.taskmonium.core.model.AutoBackupOutcome
import com.vkoukoutsas.taskmonium.core.model.AutoBackupStatus
import com.vkoukoutsas.taskmonium.core.model.BackupCheck
import com.vkoukoutsas.taskmonium.core.model.BackupSummary
import com.vkoukoutsas.taskmonium.core.model.DatabaseCopy
import com.vkoukoutsas.taskmonium.core.model.ExportSummary
import com.vkoukoutsas.taskmonium.core.model.ImportCounts
import com.vkoukoutsas.taskmonium.core.model.ImportPreview
import com.vkoukoutsas.taskmonium.core.model.ImportSource
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DataBackupViewModelTest {

    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val backups = FakeDatabaseBackupRepository()
    private val autoBackups = FakeAutoBackupRepository()
    private val exports = FakeExportRepository()
    private val imports = FakeImportRepository()

    private fun viewModel() = DataBackupViewModel(backups, autoBackups, exports, imports)

    @Test
    fun `Check valid populates pendingRestore and DismissRestore discards staged file`() = runTest {
        val vm = viewModel()
        val summary = BackupSummary(
            schemaVersion = SCHEMA_VERSION,
            sessionCount = SESSION_COUNT,
            goalCount = GOAL_COUNT,
            firstDay = FIRST_DAY,
            lastDay = LAST_DAY,
            sizeBytes = BACKUP_SIZE_BYTES,
        )
        backups.checkResult = BackupCheck.Valid(summary)

        vm.uiState.test {
            assertThat(awaitItem().pendingRestore).isNull()
            vm.onEvent(DataBackupEvent.Check(Uri.parse("content://backup/valid.db")))
            assertThat(awaitItem().pendingRestore).isEqualTo(summary)

            vm.onEvent(DataBackupEvent.DismissRestore)
            assertThat(awaitItem().pendingRestore).isNull()
        }
        assertThat(backups.discardStagedCalls).isEqualTo(1)
    }

    @Test
    fun `Check invalid emits failure message and keeps pendingRestore null`() = runTest {
        val vm = viewModel()
        backups.checkResult = BackupCheck.Invalid("This file is not a Taskmonium backup.")

        vm.effects.test {
            vm.onEvent(DataBackupEvent.Check(Uri.parse("content://backup/bad.db")))
            val effect = awaitItem() as DataBackupEffect.Message
            val failed = effect.message as BackupMessage.Failed
            assertThat(failed.detail).isEqualTo("This file is not a Taskmonium backup.")
        }
        assertThat(vm.uiState.value.pendingRestore).isNull()
    }

    @Test
    fun `ConfirmRestore restores checked backup and emits Restart`() = runTest {
        val vm = viewModel()
        vm.effects.test {
            vm.onEvent(DataBackupEvent.ConfirmRestore)
            assertThat(awaitItem()).isEqualTo(DataBackupEffect.Restart)
        }
        assertThat(backups.restoreCalls).isEqualTo(1)
    }

    @Test
    fun `ConfirmRestore failure emits Failed message without Restart`() = runTest {
        val vm = viewModel()
        backups.restoreError = IOException("No space left on device")

        vm.effects.test {
            vm.onEvent(DataBackupEvent.ConfirmRestore)
            val effect = awaitItem() as DataBackupEffect.Message
            val failed = effect.message as BackupMessage.Failed
            assertThat(failed.detail).isEqualTo("No space left on device")
            assertThat(failed.fallback).isEqualTo(R.string.settings_msg_nothing_changed)
            expectNoEvents()
        }
    }

    private class FakeDatabaseBackupRepository : DatabaseBackupRepository {
        override val copies: Flow<List<DatabaseCopy>> = MutableStateFlow(emptyList())
        var checkResult: BackupCheck = BackupCheck.Invalid("Not configured")
        var restoreError: IOException? = null
        var discardStagedCalls = 0
        var restoreCalls = 0

        override fun databaseSizeBytes(): Long = BACKUP_SIZE_BYTES

        override suspend fun backUpTo(uri: Uri): Long = 0L

        override suspend fun saveCopyTo(name: String, uri: Uri) = Unit

        override suspend fun check(uri: Uri): BackupCheck = checkResult

        override suspend fun checkCopy(name: String): BackupCheck = checkResult

        override suspend fun discardStaged() {
            discardStagedCalls++
        }

        override suspend fun restoreChecked() {
            restoreError?.let { throw it }
            restoreCalls++
        }
    }

    private class FakeAutoBackupRepository : AutoBackupRepository {
        override val status: Flow<AutoBackupStatus> = MutableStateFlow(AutoBackupStatus())
        override suspend fun setFolder(tree: Uri?): AutoBackupOutcome = AutoBackupOutcome.Off
        override suspend fun run(force: Boolean): AutoBackupOutcome = AutoBackupOutcome.Off
    }

    private class FakeExportRepository : ExportRepository {
        override fun suggestedFileName(): String = "export.zip"
        override suspend fun exportTo(uri: Uri, onProgress: (Float) -> Unit): ExportSummary =
            error("Not used in test")
    }

    private class FakeImportRepository : ImportRepository {
        override suspend fun preview(uri: Uri): ImportPreview = error("Not used in test")
        override suspend fun importPreviewed(source: ImportSource): ImportCounts = error("Not used in test")
        override fun discard() = Unit
    }

    private companion object {
        const val SCHEMA_VERSION = 15
        const val SESSION_COUNT = 10L
        const val GOAL_COUNT = 2L
        const val BACKUP_SIZE_BYTES = 4096L
        val FIRST_DAY: LocalDate = LocalDate.of(2026, 12, 1)
        val LAST_DAY: LocalDate = LocalDate.of(2026, 12, 7)
    }
}
