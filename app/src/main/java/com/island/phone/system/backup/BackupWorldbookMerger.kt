package com.island.phone.system.backup

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import com.island.phone.data.db.worldbook.WorldbookIdList
import com.island.phone.data.db.worldbook.WorldbookScope

// 把备份里的世界书、分类、条目合并进现有数据。要在合并预设和挂载之前做，因为挂载记的是世界书编号，编号要先对上。
// 规则：
// 1. 同一本书 = 名字一样（不分大小写）。现有没有的整本加进来，编号重新分配；现有有的，只往里补缺的东西。
// 2. 分类按名字认：现有有同名分类就用现有的，没有就加进来。
// 3. 条目按「分类 + 标题」认：现有有同一个分类里同标题的条目，现有的优先，备份的不覆盖；没有才加进来。
// 4. 只给某些角色看的条目：角色编号保持原样；备份里绑定的角色现在不在了，就从绑定里去掉，一个都不剩的条目加进来时是停用的，不会变成全局。
// 5. 返回「备份里的世界书编号 → 现有的世界书编号」，合并挂载时用它换编号。
internal object BackupWorldbookMerger {

    fun merge(db: SupportSQLiteDatabase): Map<Long, Long> {
        val q: Query = { db.query(it) }
        if (!tableExists(q, "backup.", "worldbooks")) return emptyMap()
        val idMap = HashMap<Long, Long>()
        db.query("SELECT * FROM backup.worldbooks ORDER BY id").use { c ->
            while (c.moveToNext()) {
                val backupId = c.long("id")
                val mainId = db.query(
                    "SELECT id FROM worldbooks WHERE name = ? COLLATE NOCASE ORDER BY id LIMIT 1",
                    arrayOf<Any>(c.str("name")),
                ).use { if (it.moveToFirst()) it.getLong(0) else null }
                val targetId = mainId ?: db.insertOrThrow("worldbooks", c.toValues(skip = setOf("id")))
                idMap[backupId] = targetId
                mergeContent(db, backupId, targetId)
            }
        }
        return idMap
    }

    private fun mergeContent(db: SupportSQLiteDatabase, backupBookId: Long, mainBookId: Long) {
        val categoryMap = HashMap<Long, Long>()
        db.query(
            "SELECT * FROM backup.worldbook_categories WHERE worldbookId = ? ORDER BY sortOrder, id",
            arrayOf<Any>(backupBookId),
        ).use { c ->
            while (c.moveToNext()) {
                val existing = db.query(
                    "SELECT id FROM worldbook_categories WHERE worldbookId = ? AND name = ? COLLATE NOCASE ORDER BY id LIMIT 1",
                    arrayOf<Any>(mainBookId, c.str("name")),
                ).use { if (it.moveToFirst()) it.getLong(0) else null }
                if (existing != null) {
                    categoryMap[c.long("id")] = existing
                } else {
                    val values = c.toValues(skip = setOf("id"))
                    values.put("worldbookId", mainBookId)
                    categoryMap[c.long("id")] = db.insertOrThrow("worldbook_categories", values)
                }
            }
        }
        db.query(
            "SELECT * FROM backup.worldbook_entries WHERE worldbookId = ? ORDER BY sortOrder, id",
            arrayOf<Any>(backupBookId),
        ).use { e ->
            while (e.moveToNext()) {
                val oldCategory = e.longOrNull("categoryId")
                val newCategory: Long? = if (oldCategory == null) null else categoryMap[oldCategory]
                if (entryExists(db, mainBookId, newCategory, e.str("title"))) continue
                insertEntry(db, e, mainBookId, newCategory)
            }
        }
    }

    private fun entryExists(db: SupportSQLiteDatabase, bookId: Long, categoryId: Long?, title: String): Boolean =
        if (categoryId == null) {
            db.exists(
                "SELECT COUNT(*) FROM worldbook_entries WHERE worldbookId = ? AND categoryId IS NULL AND title = ?",
                bookId,
                title,
            )
        } else {
            db.exists(
                "SELECT COUNT(*) FROM worldbook_entries WHERE worldbookId = ? AND categoryId = ? AND title = ?",
                bookId,
                categoryId,
                title,
            )
        }

    private fun insertEntry(db: SupportSQLiteDatabase, e: Cursor, bookId: Long, categoryId: Long?) {
        val values = e.toValues(skip = setOf("id", "worldbookId", "categoryId"))
        values.put("worldbookId", bookId)
        if (categoryId == null) values.putNull("categoryId") else values.put("categoryId", categoryId)
        if (e.int("scope") == WorldbookScope.CHARACTER) {
            val kept = WorldbookIdList.parse(e.str("bindIds")).filter {
                db.exists("SELECT COUNT(*) FROM characters WHERE id = ?", it)
            }
            values.put("bindIds", WorldbookIdList.format(kept))
            if (kept.isEmpty()) values.put("enabled", 0)
        }
        db.insertOrThrow("worldbook_entries", values)
    }
}
