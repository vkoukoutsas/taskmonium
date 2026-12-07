package com.vkoukoutsas.taskmonium.core.database.di

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.SensitiveHealthDatabase
import com.vkoukoutsas.taskmonium.core.database.entity.SensitiveRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SensitiveRecordValueEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** REV-15: sensitive DB enables `PRAGMA secure_delete = ON` and truncates WAL on `deleteAll()`. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class DatabaseModuleTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var db: SensitiveHealthDatabase? = null

    @Before
    fun setUp() {
        context.deleteDatabase(SensitiveHealthDatabase.NAME)
    }

    @After
    fun tearDown() {
        db?.close()
        context.deleteDatabase(SensitiveHealthDatabase.NAME)
    }

    @Test
    fun `providesSensitiveDatabase enables secure_delete and deleteAll truncates WAL`() = runTest {
        val sensitiveDb = DatabaseModule.providesSensitiveDatabase(context).also { db = it }
        val writable = sensitiveDb.openHelper.writableDatabase
        writable.query("PRAGMA secure_delete").use { cursor ->
            assertThat(cursor.moveToFirst()).isTrue()
            assertThat(cursor.getInt(0)).isEqualTo(1)
        }

        val sentinel = "sensitive-secret-payload-rev15"
        val dao = sensitiveDb.sensitiveRecordDao()
        dao.upsertRecordsWithValues(
            records = listOf(
                SensitiveRecordEntity(
                    hcId = "s1",
                    recordType = "sexual_activity",
                    startMs = 1_000L,
                    endMs = 1_000L,
                    startZoneOffsetSeconds = 0,
                    endZoneOffsetSeconds = 0,
                    sourcePackage = sentinel,
                    recordingMethod = null,
                    deviceType = null,
                    lastModifiedMs = 1_000L,
                    syncedAtMs = 1_000L,
                ),
            ),
            values = listOf(SensitiveRecordValueEntity("s1", "protection", textValue = sentinel)),
        )

        dao.deleteAll()

        assertThat(dao.recordCount("sexual_activity")).isEqualTo(0)
        assertThat(dao.valuesOf(listOf("s1"))).isEmpty()
        val dbFile = context.getDatabasePath(SensitiveHealthDatabase.NAME)
        val walFile = File(dbFile.path + "-wal")
        assertThat(walFile.exists() && walFile.length() > 0L).isFalse()

        sensitiveDb.close()
        db = null

        val needle = sentinel.toByteArray(Charsets.UTF_8)
        assertThat(containsBytes(dbFile.readBytes(), needle)).isFalse()
        if (walFile.exists()) {
            assertThat(containsBytes(walFile.readBytes(), needle)).isFalse()
        }
    }

    @Suppress("ReturnCount") // byte search
    private fun containsBytes(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || haystack.size < needle.size) return false
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }
}
