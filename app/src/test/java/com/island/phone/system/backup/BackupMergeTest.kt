package com.island.phone.system.backup

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.island.phone.core.text.CjkBigramTokenizer
import com.island.phone.data.db.DB_NAME
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryType
import com.island.phone.data.db.memory.MemoryVisibility
import com.island.phone.data.db.memory.TimePrecision
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 备份合并的测试：用两个真实的数据库（现有的和备份的）跑一遍扩描和合并。
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupMergeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var main: IslandDatabase? = null
    private var source: IslandDatabase? = null
    private val sourceName = "backup_src.db"

    @After
    fun cleanup() {
        main?.close()
        source?.close()
        context.deleteDatabase(DB_NAME)
        context.deleteDatabase(sourceName)
    }

    private fun openMain(): IslandDatabase {
        val db = IslandDatabase.build(context)
        main = db
        db.openHelper.writableDatabase
        return db
    }

    private fun openSource(): IslandDatabase {
        val db = Room.databaseBuilder(context, IslandDatabase::class.java, sourceName)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
        source = db
        db.openHelper.writableDatabase
        return db
    }

    private fun finishSource(): String {
        source?.close()
        source = null
        return context.getDatabasePath(sourceName).absolutePath
    }

    private fun record(
        ownerId: Long = 1,
        content: String = "一起看日出",
        hash: String = "hash-1",
        recordedAt: Long = 2000L,
        updatedAt: Long = 2000L,
        edited: Boolean = false,
    ) = MemoryRecordEntity(
        ownerScope = MemoryOwnerScope.CHARACTER,
        ownerId = ownerId,
        visibility = MemoryVisibility.PRIVATE,
        sourceApp = "chat",
        sourceType = "chat",
        eventTimeStart = 1000L,
        recordedAt = recordedAt,
        updatedAt = updatedAt,
        timePrecision = TimePrecision.DAY,
        timezone = "Asia/Shanghai",
        content = content,
        summary = content,
        importance = 3,
        confidence = 0.9,
        memoryType = MemoryType.EVENT,
        contentHash = hash,
        editedByUser = edited,
    )

    private fun scalar(db: IslandDatabase, sql: String): String =
        db.openHelper.readableDatabase.query(sql).use {
            it.moveToFirst()
            it.getString(0) ?: ""
        }

    private fun mergeInto(target: IslandDatabase, path: String, skip: Boolean) {
        val db = target.openHelper.writableDatabase
        db.execSQL("ATTACH DATABASE ? AS backup", arrayOf<Any>(path))
        try {
            db.beginTransaction()
            try {
                BackupMerger.mergeStructured(db, skip)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            db.execSQL("DETACH DATABASE backup")
        }
    }

    private fun scan(target: IslandDatabase, path: String): BackupPreview {
        val db = target.openHelper.writableDatabase
        db.execSQL("ATTACH DATABASE ? AS backup", arrayOf<Any>(path))
        try {
            db.beginTransaction()
            try {
                return BackupScanner.scanAttached(db)
            } finally {
                db.endTransaction()
            }
        } finally {
            db.execSQL("DETACH DATABASE backup")
        }
    }

    private fun addGrant(db: IslandDatabase, apps: String) {
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO memory_access_grants (ownerScope, ownerId, readerScope, readerId, apps, scenes, canWriteBack, createdAt, updatedAt) " +
                "VALUES (0, 1, 0, 2, '$apps', '[]', 0, 1, 1)",
        )
    }

    @Test
    fun editedMemoryInMainIsNotOverwritten() {
        val target = openMain()
        runBlocking { target.memoryDao().insertRecordWithIndex(record(content = "我手动改过的", hash = "a", edited = true)) }
        val backup = openSource()
        runBlocking { backup.memoryDao().insertRecordWithIndex(record(content = "备份里的新内容", hash = "b", updatedAt = 9000L)) }
        val path = finishSource()

        mergeInto(target, path, skip = false)

        assertEquals("我手动改过的", scalar(target, "SELECT content FROM memory_records WHERE id = 1"))
        assertEquals("1", scalar(target, "SELECT COUNT(*) FROM memory_records"))
    }

    @Test
    fun conflictingIdIsRenumberedAndSearchable() {
        val target = openMain()
        runBlocking { target.memoryDao().insertRecordWithIndex(record(ownerId = 1, content = "一起看日出", hash = "a")) }
        val backup = openSource()
        runBlocking {
            backup.memoryDao().insertRecordWithIndex(
                record(ownerId = 2, content = "海边散步", hash = "b", recordedAt = 5000L),
            )
        }
        val path = finishSource()

        val preview = scan(target, path)
        assertEquals(1, preview.conflicts)

        mergeInto(target, path, skip = false)

        assertEquals("2", scalar(target, "SELECT COUNT(*) FROM memory_records"))
        assertEquals("海边散步", scalar(target, "SELECT content FROM memory_records WHERE ownerId = 2"))
        val found = runBlocking { target.memoryDao().searchIds(CjkBigramTokenizer.matchQuery("散步"), 10) }
        assertEquals(1, found.size)
    }

    @Test
    fun unknownAppGrantIsFlaggedAndSkipped() {
        val target = openMain()
        val backup = openSource()
        addGrant(backup, "[\"chat\",\"不存在的app\"]")
        val path = finishSource()

        val preview = scan(target, path)
        assertTrue(preview.hasProblems)
        assertEquals(ProblemKind.GRANT_UNKNOWN_APP, preview.problems.first().kind)

        mergeInto(target, path, skip = true)
        assertEquals("0", scalar(target, "SELECT COUNT(*) FROM memory_access_grants"))
    }

    @Test
    fun presetBodyIsAdoptedOnlyWhenMainWasNotEdited() {
        val target = openMain()
        val insertProfile = "INSERT INTO preset_profiles (scene, name, official, inUse, version, createdAt, updatedAt) VALUES ('chat', '官方', 1, 1, 1, 1, 1)"
        fun insertItem(db: IslandDatabase, body: String) = db.openHelper.writableDatabase.execSQL(
            "INSERT INTO preset_items (presetId, stableCode, displayName, promptTitle, contentSource, body, defaultBody, enabled, sortOrder, itemTag, taskLimit, version, deletable) " +
                "VALUES (1, 'STYLE', '文风', '文风', 0, '$body', '默认', 1, 1000, 0, '[]', 1, 1)",
        )
        target.openHelper.writableDatabase.execSQL(insertProfile)
        insertItem(target, "默认")

        val backup = openSource()
        backup.openHelper.writableDatabase.execSQL(insertProfile)
        insertItem(backup, "备份改过")
        val path = finishSource()

        mergeInto(target, path, skip = false)

        assertEquals("备份改过", scalar(target, "SELECT body FROM preset_items WHERE stableCode = 'STYLE'"))
        assertEquals("1", scalar(target, "SELECT COUNT(*) FROM preset_profiles"))
    }
}
