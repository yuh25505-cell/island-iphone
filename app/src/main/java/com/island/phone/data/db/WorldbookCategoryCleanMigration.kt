package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.island.phone.data.db.preset.PresetLimits

// 数据库版本从 13 升到 14：清掉世界书里留着的「条目分类」旧数据。
// 条目不删：每本留着条目分类的书，条目先按原来的读取顺序（先分类顺序、再条目顺序、没分类的在最后）重新编号，
// 再把所有条目的分类字段清空，最后把分类表里的行全部删掉。表和字段本身这一步还在，后面一步再删。
// 世界书、挂载、预设、聊天记录都不碰。
val MIGRATION_13_14 = object : Migration(13, 14) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val bookIds = mutableListOf<Long>()
        db.query("SELECT DISTINCT worldbookId FROM worldbook_categories").use { cursor ->
            while (cursor.moveToNext()) bookIds.add(cursor.getLong(0))
        }
        bookIds.forEach { bookId ->
            val entryIds = mutableListOf<Long>()
            db.query(
                "SELECT e.id FROM worldbook_entries e LEFT JOIN worldbook_categories c ON c.id = e.categoryId " +
                    "WHERE e.worldbookId = $bookId " +
                    "ORDER BY CASE WHEN c.id IS NULL THEN 1 ELSE 0 END ASC, c.sortOrder ASC, e.sortOrder ASC, e.id ASC",
            ).use { cursor ->
                while (cursor.moveToNext()) entryIds.add(cursor.getLong(0))
            }
            entryIds.forEachIndexed { index, id ->
                db.execSQL("UPDATE worldbook_entries SET sortOrder = ${(index + 1) * PresetLimits.SORT_GAP} WHERE id = $id")
            }
        }
        db.execSQL("UPDATE worldbook_entries SET categoryId = NULL WHERE categoryId IS NOT NULL")
        db.execSQL("DELETE FROM worldbook_categories")
    }
}
