package com.vkoukoutsas.taskmonium.core.healthconnect

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.PermissionController
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.log.AppLog
import com.vkoukoutsas.taskmonium.core.common.log.LogLevel
import com.vkoukoutsas.taskmonium.core.common.log.LogSink
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.model.HealthAvailability
import com.vkoukoutsas.taskmonium.core.model.HealthDataType
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.Instant
import java.time.ZoneId

/** REV-06: re-checked Health Connect client, injected [TimeSource] in oldest-record probe, and zero-length guard. */
@OptIn(ExperimentalCoroutinesApi::class)
class HealthConnectDataSourceTest {
    private var sdkStatus = HealthConnectClient.SDK_UNAVAILABLE
    private var clientCreations = 0
    private var aggregateCalls = 0
    private var nowMillis = 1_700_000_123_456L
    private var capturedReadRequest: ReadRecordsRequest<*>? = null
    private var readRecordsError: Throwable = IllegalStateException("captured")
    private var grantedPermissions: Set<String> = setOf(HealthPermissionNames.READ_STEPS)

    private val timeSource = object : TimeSource {
        override fun nowMillis(): Long = this@HealthConnectDataSourceTest.nowMillis
        override fun zone(): ZoneId = ZoneId.of("UTC")
    }

    private val featuresProxy = Proxy.newProxyInstance(
        HealthConnectFeatures::class.java.classLoader,
        arrayOf(HealthConnectFeatures::class.java),
    ) { _, method, _ ->
        when (method.name) {
            "getFeatureStatus" -> HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
            else -> error("Unexpected HealthConnectFeatures call: ${method.name}")
        }
    } as HealthConnectFeatures

    private val permissionControllerProxy = Proxy.newProxyInstance(
        PermissionController::class.java.classLoader,
        arrayOf(PermissionController::class.java),
    ) { _, method, _ ->
        when (method.name) {
            "getGrantedPermissions" -> grantedPermissions
            "revokeAllPermissions" -> Unit
            else -> error("Unexpected PermissionController call: ${method.name}")
        }
    } as PermissionController

    private val clientProxy = Proxy.newProxyInstance(
        HealthConnectClient::class.java.classLoader,
        arrayOf(HealthConnectClient::class.java),
    ) { _, method, args ->
        when (method.name) {
            "getPermissionController" -> permissionControllerProxy

            "getFeatures" -> featuresProxy

            "getChangesToken" -> "token-1"

            "readRecords" -> {
                capturedReadRequest = args?.firstOrNull() as? ReadRecordsRequest<*>
                throw readRecordsError
            }

            "aggregate" -> {
                aggregateCalls++
                throw IllegalStateException("unexpected aggregate")
            }

            else -> error("Unexpected HealthConnectClient call: ${method.name}")
        }
    } as HealthConnectClient

    private val dataSource = HealthConnectDataSource(
        ioDispatcher = UnconfinedTestDispatcher(),
        timeSource = timeSource,
        sdkStatusProvider = { sdkStatus },
        clientFactory = {
            clientCreations++
            clientProxy
        },
        declaredPermissionsProvider = {
            setOf(HealthPermissionNames.READ_STEPS, HealthPermissionNames.READ_EXERCISE)
        },
        sdkInt = 33,
    )

    @Test
    fun `client is re-checked when Health Connect becomes available or requires update`() = runTest {
        assertThat(dataSource.availability()).isEqualTo(HealthAvailability.NOT_INSTALLED)
        assertThat(dataSource.permissions()).isEqualTo(HealthPermissionState.NONE)
        assertThat(dataSource.changesToken(setOf(HealthDataType.STEPS))).isEqualTo(HealthRead.Unavailable)
        assertThat(clientCreations).isEqualTo(0)

        // Health Connect gets installed without restarting the app process.
        sdkStatus = HealthConnectClient.SDK_AVAILABLE
        assertThat(dataSource.availability()).isEqualTo(HealthAvailability.AVAILABLE)
        assertThat(dataSource.permissions().steps).isTrue()
        assertThat(dataSource.changesToken(setOf(HealthDataType.STEPS))).isEqualTo(HealthRead.Ok("token-1"))
        assertThat(clientCreations).isGreaterThan(0)

        // Later provider update requirement is also observed immediately.
        sdkStatus = HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED
        assertThat(dataSource.availability()).isEqualTo(HealthAvailability.UPDATE_REQUIRED)
        assertThat(dataSource.changesToken(setOf(HealthDataType.STEPS))).isEqualTo(HealthRead.Unavailable)
    }

    @Test
    fun `oldestRecordMillis uses injected TimeSource rather than wall clock`() = runTest {
        sdkStatus = HealthConnectClient.SDK_AVAILABLE
        nowMillis = 1_700_000_123_456L

        val result = dataSource.oldestRecordMillis(HealthDataType.STEPS)

        assertThat(result).isInstanceOf(HealthRead.Failed::class.java)
        assertThat(capturedReadRequest?.timeRangeFilter)
            .isEqualTo(TimeRangeFilter.before(Instant.ofEpochMilli(1_700_000_123_456L)))
    }

    @Test
    fun `sessionValues skips aggregate IPC for zero-length sessions`() = runTest {
        sdkStatus = HealthConnectClient.SDK_AVAILABLE
        val zeroLength = HealthSession(
            id = "zero",
            startMillis = 5_000L,
            endMillis = 5_000L,
            zoneOffsetSeconds = 0,
            hcType = 0,
            activityKey = "walking",
            title = null,
            sourcePackage = "com.watch",
            recordingMethod = null,
            activeMillis = 0L,
            lastModifiedMillis = 0L,
        )

        val result = dataSource.sessionValues(zeroLength, setOf(HealthDataType.STEPS))

        assertThat(result).isEqualTo(HealthRead.Ok(emptyMap<String, Double>()))
        assertThat(aggregateCalls).isEqualTo(0)
    }

    @Test
    fun `REV-15 read failures log exception class names without raw Throwable messages`() = runTest {
        sdkStatus = HealthConnectClient.SDK_AVAILABLE
        readRecordsError = IllegalStateException(
            "secret weight=72.5kg",
            IllegalArgumentException("secret package com.cycle.app"),
        )
        val logged = mutableListOf<Triple<LogLevel, String, Throwable?>>()
        AppLog.install(LogSink { level, _, message, error -> logged += Triple(level, message, error) })
        try {
            val result = dataSource.oldestRecordMillis(HealthDataType.STEPS)

            assertThat(result).isInstanceOf(HealthRead.Failed::class.java)
            assertThat(logged).hasSize(1)
            val (level, message, error) = logged.single()
            assertThat(level).isEqualTo(LogLevel.WARN)
            assertThat(error).isNull()
            assertThat(message).contains("oldest steps")
            assertThat(message).contains("java.lang.IllegalStateException")
            assertThat(message).contains("java.lang.IllegalArgumentException")
            assertThat(message).doesNotContain("72.5kg")
            assertThat(message).doesNotContain("com.cycle.app")
            assertThat(message).doesNotContain("secret")
        } finally {
            AppLog.install(LogSink { _, _, _, _ -> })
        }
    }
}
