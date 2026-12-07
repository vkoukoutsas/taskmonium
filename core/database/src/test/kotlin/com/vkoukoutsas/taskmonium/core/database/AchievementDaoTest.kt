package com.vkoukoutsas.taskmonium.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.entity.AchievementEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** REV-18: [AchievementDao.markCelebrated] chunks updates past SQLite's bind-parameter limit. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class AchievementDaoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        TaskmoniumDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val dao = db.achievementDao()

    @After
    fun tearDown() = db.close()

    @Test
    fun `markCelebrated chunks updates past 1000 uids`() = runTest {
        val count = 1_205
        val uids = (0 until count).map { "ach-$it" }
        val pendingUid = "ach-keep-uncelebrated"
        dao.insertNew((uids + pendingUid).mapIndexed { i, uid -> achievement(uid, threshold = i + 1) })

        dao.markCelebrated(uids)

        val uncelebrated = dao.uncelebrated()
        assertThat(uncelebrated.map { it.uid }).containsExactly(pendingUid)
        val all = dao.all().associateBy { it.uid }
        assertThat(uids.all { all.getValue(it).celebrated }).isTrue()
    }

    private fun achievement(uid: String, threshold: Int) = AchievementEntity(
        uid = uid,
        kind = "COMPLETIONS",
        ruleUid = "rule-1",
        ruleName = "Goal",
        scope = "RULE",
        scopeRef = "",
        scopeName = null,
        threshold = threshold,
        earnedDay = 100L,
        earnedAtMs = 1_000L,
        source = "BACKFILL",
        celebrated = false,
    )
}
