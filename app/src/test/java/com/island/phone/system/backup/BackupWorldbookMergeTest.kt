package com.island.phone.system.backup

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.island.phone.data.db.DB_NAME
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetWorldbookSlot
import com.island.phone.data.db.preset.WorldbookMountEntity
import com.island.phone.data.db.worldbook.WorldbookCategoryEntity
import com.island.phone.data.db.worldbook.WorldbookEntity
import com.island.phone.data.db.worldbook.WorldbookEntryEntity
import com.island.phone.data.db.worldbook.WorldbookScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 世界书合并导入的测试：用两个真实的数据库（现有的和备份的）合并一遍，看世界书、分类、条目和挂载的编号是否对得上。
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupWorldbookMergeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var main: IslandDatabase? = null
    private var source: IslandDatabase? = null
    private val sourceName = "backup_worldbook_src.db"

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

    private fun scalar(db: IslandDatabase, sql: String): String =
        db.openHelper.readableDatabase.query(sql).use {
            it.moveToFirst()
            it.getString(0) ?: ""
        }

    private fun mergeInto(target: IslandDatabase, path: String) {
        val db = target.openHelper.writableDatabase
        db.execSQL("ATTACH DATABASE ? AS backup", arrayOf<Any>(path))
        try {
            db.beginTransaction()
            try {
                BackupMerger.mergeStructured(db, false)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            db.execSQL("DETACH DATABASE backup")
        }
    }

    private fun book(name: String) = WorldbookEntity(name = name, createdAt = 1, updatedAt = 1)

    private fun category(bookId: Long, name: String) =
        WorldbookCategoryEntity(worldbookId = bookId, name = name, sortOrder = 1000)

    private fun entry(
        bookId: Long,
        categoryId: Long?,
        title: String,
        body: String,
        sortOrder: Long = 1000,
        scope: Int = WorldbookScope.GLOBAL,
        bindIds: String = "[]",
    ) = WorldbookEntryEntity(
        worldbookId = bookId,
        categoryId = categoryId,
        title = title,
        body = body,
        sortOrder = sortOrder,
        scope = scope,
        bindIds = bindIds,
        createdAt = 1,
        updatedAt = 1,
    )

    @Test
    fun booksMergeByNameAndMountsFollowTheNewNumbers() {
        val target = openMain()
        val mainSchool = runBlocking { target.worldbookDao().insertBook(book("魔法学院")) }
        val mainPlaces = runBlocking { target.worldbookDao().insertCategory(category(mainSchool, "地点")) }
        runBlocking { target.worldbookDao().insertEntry(entry(mainSchool, mainPlaces, "图书馆", "现有的写法")) }

        val backup = openSource()
        // 备份里科幻书的编号是 1，魔法学院是 2，和现有的编号正好反过来
        val scifi = runBlocking { backup.worldbookDao().insertBook(book("科幻")) }
        val school = runBlocking { backup.worldbookDao().insertBook(book("魔法学院")) }
        val schoolPlaces = runBlocking { backup.worldbookDao().insertCategory(category(school, "地点")) }
        runBlocking {
            backup.worldbookDao().insertEntry(entry(school, schoolPlaces, "图书馆", "备份里的写法"))
            backup.worldbookDao().insertEntry(entry(school, schoolPlaces, "钟楼", "新的", sortOrder = 2000))
            backup.worldbookDao().insertEntry(
                entry(scifi, null, "飞船", "只给已经不存在的角色", scope = WorldbookScope.CHARACTER, bindIds = "[5]"),
            )
            backup.presetDao().insertMount(
                WorldbookMountEntity(scene = PresetScene.CHAT, slot = PresetWorldbookSlot.HIGHEST, worldbookId = scifi),
            )
            backup.presetDao().insertMount(
                WorldbookMountEntity(scene = PresetScene.CHAT, slot = PresetWorldbookSlot.BEFORE, worldbookId = school),
            )
        }
        val path = finishSource()

        mergeInto(target, path)

        assertEquals("2", scalar(target, "SELECT COUNT(*) FROM worldbooks"))
        assertEquals("1", scalar(target, "SELECT COUNT(*) FROM worldbook_categories WHERE name = '地点'"))
        // 图书馆现有的优先、不重复；钟楼补进来；飞船跟着科幻整本进来
        assertEquals("3", scalar(target, "SELECT COUNT(*) FROM worldbook_entries"))
        assertEquals("现有的写法", scalar(target, "SELECT body FROM worldbook_entries WHERE title = '图书馆'"))
        assertEquals(
            mainSchool.toString(),
            scalar(target, "SELECT worldbookId FROM worldbook_entries WHERE title = '钟楼'"),
        )
        // 绑定的角色现在不在了：绑定去掉，条目停用，不会变成全局
        assertEquals("0", scalar(target, "SELECT enabled FROM worldbook_entries WHERE title = '飞船'"))
        assertEquals("[]", scalar(target, "SELECT bindIds FROM worldbook_entries WHERE title = '飞船'"))
        assertEquals("1", scalar(target, "SELECT scope FROM worldbook_entries WHERE title = '飞船'"))

        // 挂载的世界书编号换成了现有数据里的新编号
        val scifiNow = scalar(target, "SELECT id FROM worldbooks WHERE name = '科幻'")
        assertEquals(scifiNow, scalar(target, "SELECT worldbookId FROM worldbook_mounts WHERE slot = 0"))
        assertEquals(mainSchool.toString(), scalar(target, "SELECT worldbookId FROM worldbook_mounts WHERE slot = 1"))
        assertEquals("2", scalar(target, "SELECT COUNT(*) FROM worldbook_mounts"))
    }

    @Test
    fun mountsPointingAtMissingBooksOrMissingCharactersAreNotCopied() {
        val target = openMain()
        val backup = openSource()
        val kept = runBlocking { backup.worldbookDao().insertBook(book("设定")) }
        runBlocking {
            backup.presetDao().insertMount(
                WorldbookMountEntity(scene = PresetScene.CHAT, slot = PresetWorldbookSlot.HIGHEST, worldbookId = kept),
            )
            // 书不存在
            backup.presetDao().insertMount(
                WorldbookMountEntity(scene = PresetScene.MEET, slot = PresetWorldbookSlot.HIGHEST, worldbookId = 99),
            )
            // 角色现在不存在
            backup.presetDao().insertMount(
                WorldbookMountEntity(
                    scene = PresetScene.DREAM,
                    ownerType = 1,
                    ownerId = 8,
                    slot = PresetWorldbookSlot.HIGHEST,
                    worldbookId = kept,
                ),
            )
        }
        val path = finishSource()

        mergeInto(target, path)

        assertEquals("1", scalar(target, "SELECT COUNT(*) FROM worldbooks"))
        assertEquals("1", scalar(target, "SELECT COUNT(*) FROM worldbook_mounts"))
        assertEquals("chat", scalar(target, "SELECT scene FROM worldbook_mounts"))
    }
}
