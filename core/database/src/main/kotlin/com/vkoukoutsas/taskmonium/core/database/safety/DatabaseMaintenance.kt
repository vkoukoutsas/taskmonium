package com.vkoukoutsas.taskmonium.core.database.safety

import com.vkoukoutsas.taskmonium.core.database.TaskmoniumDatabase
import java.io.File
import javax.inject.Inject

/** D-2: the two operations a backup and a restore need from the open database, without exposing Room. */
class DatabaseMaintenance @Inject constructor(private val database: TaskmoniumDatabase) {

    /** Writes a consistent copy of the whole database to [file] (`VACUUM INTO`). Call off the main thread. */
    fun vacuumInto(file: File) {
        file.delete()
        val path = file.path.replace("'", "''")
        database.openHelper.writableDatabase.execSQL("VACUUM INTO '$path'")
    }

    /** Closes the database before its file is replaced. The process must restart afterwards. */
    fun close() = database.close()
}
