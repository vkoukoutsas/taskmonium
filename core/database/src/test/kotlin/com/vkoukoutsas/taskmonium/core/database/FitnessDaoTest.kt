package com.vkoukoutsas.taskmonium.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.di.SecureDeleteCallback
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.FitnessHourEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HiddenActivitySessionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** FIT-03 on Room (Robolectric's SQLite): upserts never duplicate, ranges are half-open, values ride along. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class FitnessDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        TaskmoniumDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val dao = db.fitnessDao()

    @After
    fun tearDown() = db.close()

    @Test
    fun `hours upsert by metric and hour, and a range is half-open`() = runTest {
        dao.upsertHours(listOf(hour(0, 100.0), hour(1, 250.0), hour(2, 40.0)))
        dao.upsertHours(listOf(hour(1, 300.0, synced = 9))) // re-import of the same hour replaces it
        val hours = dao.observeHours("steps", 0, 2 * HOUR).first()
        assertThat(hours.map { it.value }).containsExactly(100.0, 300.0).inOrder()
        assertThat(dao.hourCount()).isEqualTo(3)
        assertThat(dao.latestHourStart()).isEqualTo(2 * HOUR)
        assertThat(dao.observeEarliestHourStart().first()).isEqualTo(0)
        assertThat(dao.observeHours("distance", 0, 10 * HOUR).first()).isEmpty() // another metric, no rows
    }

    @Test
    fun `sessions overlapping a range come with their steps`() = runTest {
        dao.upsertSessionsWithValues(
            listOf(session("walk", start = 0, end = 2 * HOUR), session("ride", start = 5 * HOUR, end = 6 * HOUR)),
            listOf(ActivitySessionValueEntity("walk", "steps", 4980.0)),
        )
        val inRange = dao.observeSessionsInRange(HOUR, 5 * HOUR + 1).first()
        assertThat(inRange.map { it.session.hcId }).containsExactly("walk", "ride").inOrder()
        assertThat(inRange.first().steps).isEqualTo(4980.0)
        assertThat(inRange.last().steps).isNull()
        assertThat(dao.observeSessionsInRange(2 * HOUR, 5 * HOUR).first()).isEmpty() // end and start are exclusive
        assertThat(dao.latestSessionEnd()).isEqualTo(6 * HOUR)

        dao.upsertSessionsWithValues(listOf(session("walk", start = 0, end = 3 * HOUR)), emptyList())
        assertThat(dao.sessionCount()).isEqualTo(2)
        assertThat(dao.observeSession("walk").first()?.session?.endMs).isEqualTo(3 * HOUR)
        assertThat(dao.observeSession("walk").first()?.steps).isEqualTo(4980.0) // values are kept on update
    }

    /** FIT-19: a hidden session leaves the ranges, survives a re-import and comes back when shown. */
    @Test
    fun `hidden sessions leave the range and survive a re-import`() = runTest {
        dao.upsertSessionsWithValues(
            listOf(session("walk", start = 0, end = HOUR), session("ride", start = 2 * HOUR, end = 3 * HOUR)),
            emptyList(),
        )
        dao.hide(HiddenActivitySessionEntity("ride", hiddenAtMs = 5))
        dao.hide(HiddenActivitySessionEntity("ride", hiddenAtMs = 9)) // already hidden: ignored
        assertThat(dao.observeSessionsInRange(0, 4 * HOUR).first().map { it.session.hcId }).containsExactly("walk")
        assertThat(dao.observeHiddenSessions().first().map { it.session.hcId }).containsExactly("ride")
        assertThat(dao.observeIsHidden("ride").first()).isTrue()
        assertThat(dao.observeIsHidden("walk").first()).isFalse()

        dao.upsertSessionsWithValues(listOf(session("ride", start = 2 * HOUR, end = 4 * HOUR)), emptyList())
        assertThat(dao.observeSessionsInRange(0, 5 * HOUR).first().map { it.session.hcId }).containsExactly("walk")
        assertThat(dao.observeSession("ride").first()).isNotNull() // the detail screen still opens it
        assertThat(dao.sessionCount()).isEqualTo(2)

        dao.unhide("ride")
        assertThat(dao.observeSessionsInRange(0, 5 * HOUR).first().map { it.session.hcId })
            .containsExactly("walk", "ride").inOrder()
        assertThat(dao.observeHiddenSessions().first()).isEmpty()
    }

    /** ARCH-15: the index-walking "latest" queries still see every metric and the recent sessions. */
    @Test
    fun `latest hour covers every metric and latest end the recent sessions`() = runTest {
        assertThat(dao.latestHourStart()).isNull()
        assertThat(dao.latestSessionEnd()).isNull()
        dao.upsertHours(
            listOf(
                hour(5, 10.0),
                FitnessHourEntity("distance", 9 * HOUR, 1.0, 1),
                FitnessHourEntity("active", 7 * HOUR, 1.0, 1),
            ),
        )
        assertThat(dao.latestHourStart()).isEqualTo(9 * HOUR)

        dao.upsertSessionsWithValues(
            listOf(
                session("hike", start = 0, end = 30 * HOUR), // started earlier, ended last
                session("walk", start = 20 * HOUR, end = 21 * HOUR),
            ),
            emptyList(),
        )
        assertThat(dao.latestSessionEnd()).isEqualTo(30 * HOUR)
    }

    @Test
    fun `REV-18 earliest hour skip-scan covers every metric and tracks updates`() = runTest {
        assertThat(dao.observeEarliestHourStart().first()).isNull()
        val rows = (10L..40L).map { hour(it, 10.0) } +
            listOf(
                FitnessHourEntity("distance", 6 * HOUR, 1.0, 1),
                FitnessHourEntity("active", 3 * HOUR, 1.0, 1),
                FitnessHourEntity("distance", 20 * HOUR, 2.0, 1),
            )
        dao.upsertHours(rows)
        assertThat(dao.observeEarliestHourStart().first()).isEqualTo(3 * HOUR)

        dao.upsertHours(listOf(hour(1, 5.0)))
        assertThat(dao.observeEarliestHourStart().first()).isEqualTo(HOUR)
    }

    @Test
    fun `REV-15 deleteAll clears hidden_activity_sessions and truncates WAL`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "fitness-delete-all-test.db"
        context.deleteDatabase(dbName)
        val fileDb = Room.databaseBuilder(context, TaskmoniumDatabase::class.java, dbName)
            .addCallback(SecureDeleteCallback)
            .build()
        try {
            val fileDao = fileDb.fitnessDao()
            val sentinel = "secret-fitness-session-title"
            fileDao.upsertSessionsWithValues(
                listOf(session("ride", start = 0, end = HOUR).copy(title = sentinel)),
                listOf(ActivitySessionValueEntity("ride", "steps", 500.0)),
            )
            fileDao.hide(HiddenActivitySessionEntity("ride", hiddenAtMs = 42L))
            assertThat(fileDao.allHidden()).hasSize(1)
            assertThat(fileDao.observeIsHidden("ride").first()).isTrue()

            fileDao.deleteAll()

            assertThat(fileDao.allHidden()).isEmpty()
            assertThat(fileDao.observeIsHidden("ride").first()).isFalse()
            assertThat(fileDao.sessionCount()).isEqualTo(0)

            // Re-importing the same session ID must not inherit the cleared hidden marker.
            fileDao.upsertSessionsWithValues(listOf(session("ride", start = 0, end = HOUR)), emptyList())
            assertThat(fileDao.observeSessionsInRange(0, 2 * HOUR).first().map { it.session.hcId })
                .containsExactly("ride")

            // Wipe again and verify WAL is truncated and sentinel bytes are overwritten.
            fileDao.deleteAll()
            val dbFile = context.getDatabasePath(dbName)
            val walFile = File(dbFile.path + "-wal")
            assertThat(walFile.exists() && walFile.length() > 0L).isFalse()
            fileDb.close()
            val needle = sentinel.toByteArray(Charsets.UTF_8)
            assertThat(containsBytes(dbFile.readBytes(), needle)).isFalse()
        } finally {
            fileDb.close()
            context.deleteDatabase(dbName)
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

    private fun hour(index: Long, steps: Double, synced: Long = 1) =
        FitnessHourEntity("steps", index * HOUR, steps, synced)

    private fun session(id: String, start: Long, end: Long) = ActivitySessionEntity(
        hcId = id,
        startMs = start,
        endMs = end,
        zoneOffsetSeconds = 3600,
        hcType = 79,
        activity = "walking",
        title = null,
        sourcePackage = "com.google.android.apps.fitness",
        recordingMethod = null,
        activeMs = end - start,
        lastModifiedMs = 0,
        syncedAtMs = 0,
    )

    private companion object {
        const val HOUR = 3_600_000L
    }
}
