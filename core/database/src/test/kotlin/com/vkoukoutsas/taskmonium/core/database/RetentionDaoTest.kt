package com.vkoukoutsas.taskmonium.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.entity.RetainedDailyTotalEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UnlockEventEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** DATA-02: only screen-time rows before the first kept day go, for every device; everything later stays. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class RetentionDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        TaskmoniumDatabase::class.java,
    ).allowMainThreadQueries().build()

    @After
    fun tearDown() = db.close()

    @Test
    fun `rows before the first kept day are deleted`() = runTest {
        db.usageSessionDao().insertAll(
            listOf(
                piece("old", day = 9),
                piece("old", day = 9, device = "other-phone"),
                piece("kept", day = 10),
                piece("kept", day = 11),
            ),
        )
        db.privacyDao().upsertTotals(
            listOf(RetainedDailyTotalEntity("bank", 9, 1_000), RetainedDailyTotalEntity("bank", 10, 2_000)),
        )
        db.unlockEventDao().insert(listOf(UnlockEventEntity(9 * DAY + 5), UnlockEventEntity(10 * DAY + 5)))

        val removed = db.retentionDao().deleteBefore(firstKeptDay = 10, firstKeptMs = 10 * DAY)

        assertThat(removed).isEqualTo(4)
        assertThat(db.usageSessionDao().latestSessionEnd()).isEqualTo(11 * DAY + 60_000)
        assertThat(db.privacyDao().allTotals().map { it.dayEpoch }).containsExactly(10L)
        assertThat(db.unlockEventDao().observeCount(0, Long.MAX_VALUE).first()).isEqualTo(1)
        assertThat(db.retentionDao().deleteBefore(10, 10 * DAY)).isEqualTo(0) // nothing left to remove
    }

    private fun piece(pkg: String, day: Long, device: String? = null) = UsageSessionEntity(
        packageName = pkg,
        startMillis = day * DAY,
        endMillis = day * DAY + 60_000,
        dayEpoch = day,
        deviceId = device,
    )

    private companion object {
        const val DAY = 86_400_000L
    }
}
