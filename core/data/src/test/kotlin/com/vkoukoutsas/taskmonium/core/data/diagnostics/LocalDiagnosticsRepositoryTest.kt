package com.vkoukoutsas.taskmonium.core.data.diagnostics

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.app.AppVersionProvider
import com.vkoukoutsas.taskmonium.core.datastore.IngestionCheckpointDataSource
import com.vkoukoutsas.taskmonium.core.model.WorkOutcome
import com.vkoukoutsas.taskmonium.core.usagestats.AppStandbyReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** INFRA-08 / D-4: job results and the report are kept on the device and never carry exception messages. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class LocalDiagnosticsRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun TestScope.repository(standby: AppStandbyReader = AppStandbyReader { "Active" }) =
        LocalDiagnosticsRepository(
            ApplicationProvider.getApplicationContext<Context>(),
            AppVersionProvider { "1.2.3" },
            standby,
            IngestionCheckpointDataSource(
                PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob())) {
                    tmp.newFile("c.preferences_pb")
                },
            ),
            StandardTestDispatcher(testScheduler),
        )

    @Test
    fun `a job's last success and last failure are kept apart, errors are class names only`() = runTest {
        val repository = repository()
        repository.recordWork("usage", WorkOutcome.SUCCESS)
        repository.recordWork("usage", WorkOutcome.RETRY, IllegalStateException("private app name"))
        repository.recordWork("fitness", WorkOutcome.FAILURE)

        val workers = repository.report().workers.associateBy { it.name }
        val usage = workers.getValue("usage")
        assertThat(usage.lastOutcome).isEqualTo(WorkOutcome.RETRY)
        assertThat(usage.lastSuccessMillis).isNotNull()
        assertThat(usage.lastFailureMillis).isNotNull()
        assertThat(usage.lastError).isEqualTo("java.lang.IllegalStateException")
        assertThat(workers.getValue("fitness").lastError).isEqualTo("no exception")
        assertThat(workers.getValue("fitness").lastSuccessMillis).isNull()
    }

    @Test
    fun `the report names the app and device, tolerates an unreadable standby bucket and clears`() = runTest {
        val repository = repository(standby = { error("no access") })
        repository.recordWork("usage", WorkOutcome.SUCCESS)

        val report = repository.report()
        assertThat(report.appVersion).isEqualTo("1.2.3")
        assertThat(report.standbyBucket).isNull()
        assertThat(report.workers).hasSize(1)

        repository.clear()
        assertThat(repository.report().workers).isEmpty()
    }

    @Test
    fun `an uncaught exception is recorded without its message and the previous handler still runs`() = runTest {
        val repository = repository()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        var forwarded: Throwable? = null
        Thread.setDefaultUncaughtExceptionHandler { _, error -> forwarded = error }
        try {
            repository.install()
            val error = IllegalArgumentException("secret goal name", IllegalStateException("inner"))
            Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), error)

            assertThat(forwarded).isSameInstanceAs(error)
            val crash = repository.report().crashes.single()
            assertThat(crash.trace).contains("java.lang.IllegalArgumentException")
            assertThat(crash.trace).contains("caused by java.lang.IllegalStateException")
            assertThat(crash.trace).doesNotContain("secret goal name")
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
    }

    @Test
    fun `only the five newest crashes are kept`() = runTest {
        val repository = repository()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, _ -> }
        try {
            repository.install()
            repeat(7) {
                Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), Error())
            }
            assertThat(repository.report().crashes).hasSize(5)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
    }
}
