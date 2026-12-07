package com.vkoukoutsas.taskmonium.core.data.export

import android.content.Context
import android.os.Build
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.portability.SourceDevice
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** This installation as exports name it (EXPORT_FORMAT §1); shared by export and import. */
@Singleton
internal class ExportDevice @Inject constructor(
    @ApplicationContext private val context: Context,
    private val time: TimeSource,
) {
    val model: String get() = Build.MODEL.orEmpty()

    /**
     * A random id for this installation, so exports of several phones merge without collisions. Kept in
     * `noBackupFilesDir`: a reinstalled or restored phone is a new id, which an import can mark as this phone
     * (DATA-09a).
     */
    @Synchronized
    fun id(): String {
        val file = File(context.noBackupFilesDir, DEVICE_ID_FILE)
        file.takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val id = UUID.randomUUID().toString()
        file.writeText(id)
        return id
    }

    fun source(): SourceDevice = SourceDevice(
        id = id(),
        label = model.ifEmpty { "Android phone" },
        model = model,
        sdkInt = Build.VERSION.SDK_INT,
        timeZone = time.zone().id,
    )

    private companion object {
        const val DEVICE_ID_FILE = "export-device-id"
    }
}
