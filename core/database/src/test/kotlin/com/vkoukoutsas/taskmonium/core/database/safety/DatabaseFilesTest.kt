package com.vkoukoutsas.taskmonium.core.database.safety

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.model.DatabaseCopyKind
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDateTime
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class DatabaseFilesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        cleanUp()
    }

    @After
    fun tearDown() {
        cleanUp()
    }

    @Test
    fun `prune keeps v14 and v15 over v9 chronologically and deletes sidecars`() {
        val dir = DatabaseFiles.copiesDir(context)
        val v9 = createCopy(dir, "before-upgrade-v9-20261101-100000.db", withSidecars = true)
        val v14 = createCopy(dir, "before-upgrade-v14-20261201-100000.db", withSidecars = true)
        val v15 = createCopy(dir, "before-upgrade-v15-20261207-100000.db")

        DatabaseFiles.prune(context, "before-upgrade-", keep = 2)

        assertThat(v15.exists()).isTrue()
        assertThat(v14.exists()).isTrue()
        assertThat(v9.exists()).isFalse()
        assertThat(File(v9.path + "-wal").exists()).isFalse()
        assertThat(File(v9.path + "-shm").exists()).isFalse()
        assertThat(File(v9.path + "-journal").exists()).isFalse()
    }

    @Test
    fun `prune breaks same-second ties numerically by schema version for v9 vs v14 and v15`() {
        val dir = DatabaseFiles.copiesDir(context)
        val v9 = createCopy(dir, "before-upgrade-v9-20261207-100000.db")
        val v14 = createCopy(dir, "before-upgrade-v14-20261207-100000.db")
        val v15 = createCopy(dir, "before-upgrade-v15-20261207-100000.db")

        DatabaseFiles.prune(context, "before-upgrade-", keep = 2)

        assertThat(v15.exists()).isTrue()
        assertThat(v14.exists()).isTrue()
        assertThat(v9.exists()).isFalse()
    }

    @Test
    fun `prune orders same-second collision suffixes numerically`() {
        val dir = DatabaseFiles.copiesDir(context)
        val base = createCopy(dir, "damaged-20261207-100000.db")
        val first = createCopy(dir, "damaged-20261207-100000-1.db")
        val second = createCopy(dir, "damaged-20261207-100000-2.db")
        val tenth = createCopy(dir, "damaged-20261207-100000-10.db")

        DatabaseFiles.prune(context, "damaged-", keep = 3)

        assertThat(tenth.exists()).isTrue()
        assertThat(second.exists()).isTrue()
        assertThat(first.exists()).isTrue()
        assertThat(base.exists()).isFalse()
    }

    @Test
    fun `copyBeforeUpgrade deletes db, wal, and shm sidecars when foldWal fails`() {
        val dbFile = DatabaseFiles.databaseFile(context)
        dbFile.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            db.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() }
            db.version = 14
        }
        File(dbFile.path + "-wal").writeText("wal-contents")

        DatabaseFiles.copyBeforeUpgrade(context, targetVersion = 15) { target ->
            File(target.path + "-shm").writeText("shm-contents")
            throw IllegalStateException("fold failed")
        }

        assertThat(DatabaseFiles.copiesDir(context).listFiles().orEmpty()).isEmpty()
    }

    @Test
    fun `copyBeforeUpgrade copies older db, folds wal, and lists copy`() {
        assumeWalFilesOpenable()
        val dbFile = DatabaseFiles.databaseFile(context)
        dbFile.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            db.rawQuery("PRAGMA journal_mode=WAL", null).use { it.moveToFirst() }
            db.execSQL("CREATE TABLE items (id INTEGER PRIMARY KEY)")
            db.execSQL("INSERT INTO items VALUES (42)")
            db.version = 14
        }

        DatabaseFiles.copyBeforeUpgrade(context, targetVersion = 15)

        val copies = DatabaseFiles.listCopies(context)
        assertThat(copies).hasSize(1)
        val copy = copies.single()
        assertThat(copy.kind).isEqualTo(DatabaseCopyKind.BEFORE_UPGRADE)
        assertThat(copy.schemaVersion).isEqualTo(14)
        val copiedFile = DatabaseFiles.copyFile(context, copy.name)!!
        assertThat(File(copiedFile.path + "-wal").exists()).isFalse()
        assertThat(File(copiedFile.path + "-shm").exists()).isFalse()
        assertThat(DatabaseFiles.readVersion(copiedFile)).isEqualTo(14)
    }

    @Test
    fun `newCopyFile avoids same-second collisions and listCopies parses suffixed copies`() {
        val stamp = LocalDateTime.of(2026, 12, 7, 12, 0, 0)
        val first = DatabaseFiles.newCopyFile(context, DatabaseCopyKind.DAMAGED, now = stamp)
        first.writeText("first")

        val second = DatabaseFiles.newCopyFile(context, DatabaseCopyKind.DAMAGED, now = stamp)
        second.writeText("second")

        val third = DatabaseFiles.newCopyFile(context, DatabaseCopyKind.DAMAGED, now = stamp)
        third.writeText("third")

        assertThat(first.name).isEqualTo("damaged-20261207-120000.db")
        assertThat(second.name).isEqualTo("damaged-20261207-120000-1.db")
        assertThat(third.name).isEqualTo("damaged-20261207-120000-2.db")
        assertThat(first.readText()).isEqualTo("first")
        assertThat(second.readText()).isEqualTo("second")

        val listed = DatabaseFiles.listCopies(context)
        assertThat(listed.map { it.name }).containsExactly(third.name, second.name, first.name).inOrder()
        assertThat(listed.map { it.kind }.toSet()).containsExactly(DatabaseCopyKind.DAMAGED)
    }

    @Test
    fun `newCopyFile formats timestamp with ASCII digits regardless of default locale`() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("th-TH-u-nu-thai"))
            val file = DatabaseFiles.newCopyFile(
                context,
                DatabaseCopyKind.BEFORE_RESTORE,
                now = LocalDateTime.of(2026, 12, 7, 9, 5, 3),
            )
            assertThat(file.name).isEqualTo("before-restore-20261207-090503.db")
        } finally {
            Locale.setDefault(previous)
        }
    }

    private fun createCopy(dir: File, name: String, withSidecars: Boolean = false): File {
        val file = File(dir, name).apply { writeText("db") }
        if (withSidecars) {
            listOf("-wal", "-shm", "-journal").forEach { suffix ->
                File(file.path + suffix).writeText("sidecar")
            }
        }
        return file
    }

    private fun cleanUp() {
        DatabaseFiles.copiesDir(context).deleteRecursively()
        val db = DatabaseFiles.databaseFile(context)
        db.delete()
        listOf("-wal", "-shm", "-journal").forEach { File(db.path + it).delete() }
    }
}
