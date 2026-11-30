package com.vkoukoutsas.taskmonium.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UsageSessionDaoTest {
    private lateinit var db: TaskmoniumDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, TaskmoniumDatabase::class.java).build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun aggregatesPerAppAndSkipsExcludedInTotals() = runTest {
        db.appDao().upsertMetadata(
            listOf(
                app("com.example.a", excluded = false),
                app("com.launcher", excluded = true),
            ),
        )
        db.usageSessionDao().replaceFromDay(
            fromDayEpoch = 100,
            sessions = listOf(
                UsageSessionEntity(packageName = "com.example.a", startMillis = 0, endMillis = 1_000, dayEpoch = 100),
                UsageSessionEntity(
                    packageName = "com.example.a",
                    startMillis = 2_000,
                    endMillis = 4_000,
                    dayEpoch = 100,
                ),
                UsageSessionEntity(
                    packageName = "com.launcher",
                    startMillis = 5_000,
                    endMillis = 9_000,
                    dayEpoch = 100,
                ),
            ),
        )

        val rows = db.usageSessionDao().observeAppUsageForDay(100).first()
        assertEquals(listOf("com.launcher", "com.example.a"), rows.map { it.packageName })
        assertEquals(3_000L, rows.first { it.packageName == "com.example.a" }.foregroundMs)
        assertEquals(2, rows.first { it.packageName == "com.example.a" }.sessionCount)

        val totals = db.usageSessionDao().observeDayTotals(100, 100).first()
        assertEquals(3_000L, totals.single().foregroundMs) // launcher excluded
    }

    @Test
    fun replaceFromDayIsIdempotent() = runTest {
        val sessions = listOf(UsageSessionEntity(packageName = "p", startMillis = 0, endMillis = 10, dayEpoch = 5))
        db.usageSessionDao().replaceFromDay(5, sessions)
        db.usageSessionDao().replaceFromDay(5, sessions)
        assertEquals(10L, db.usageSessionDao().observeAppDayTotals("p", 0, 10).first().single().foregroundMs)
    }

    @Test
    fun metadataRefreshKeepsUserChoices() = runTest {
        db.appDao().upsertMetadata(listOf(app("p", excluded = false)))
        db.appDao().setUserExcluded("p", true)
        db.appDao().upsertMetadata(listOf(app("p", excluded = false).copy(label = "Renamed")))
        val entity = db.appDao().observeApp("p").first()!!
        assertEquals("Renamed", entity.label)
        assertEquals(true, entity.userExcluded)
    }

    private fun app(pkg: String, excluded: Boolean) = AppEntity(
        packageName = pkg,
        label = pkg,
        systemCategory = "UNDEFINED",
        isInstalled = true,
        excludedByDefault = excluded,
        firstSeenMillis = 0,
    )
}
