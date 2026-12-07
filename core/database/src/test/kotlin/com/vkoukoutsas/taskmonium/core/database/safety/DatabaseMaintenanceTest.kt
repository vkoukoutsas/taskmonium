package com.vkoukoutsas.taskmonium.core.database.safety

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.TaskmoniumDatabase
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class DatabaseMaintenanceTest {

    @get:Rule val tmp = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var room: TaskmoniumDatabase

    @Before
    fun setUp() {
        context.deleteDatabase(DB_NAME)
        room = Room.databaseBuilder(context, TaskmoniumDatabase::class.java, DB_NAME).build()
    }

    @After
    fun tearDown() {
        room.close()
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun `vacuumInto binds path parameter cleanly including quotes and replaces existing file`() = runTest {
        assumeWalFilesOpenable()
        room.categoryDao().insert(CategoryEntity(name = "Study", colorArgb = 0xFF1E88E5))
        val target = File(tmp.root, "backup 'quoted' copy.db").apply { writeText("stale") }

        DatabaseMaintenance(room).vacuumInto(target)

        assertThat(target.isFile).isTrue()
        SQLiteDatabase.openDatabase(
            target.path,
            null,
            SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
        ).use { db ->
            assertThat(db.version).isEqualTo(DatabaseFiles.CURRENT_VERSION)
            db.rawQuery("SELECT name FROM categories", null).use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getString(0)).isEqualTo("Study")
            }
        }
    }

    private companion object {
        const val DB_NAME = "maintenance-test.db"
    }
}
