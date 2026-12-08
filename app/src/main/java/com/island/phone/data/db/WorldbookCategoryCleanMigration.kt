package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.island.phone.data.db.preset.PresetLimits

// 数据库版本从 13 升到 14：清掉世界书里留着的「条目分类」旧数据。
// 条目不删：每本留着条目分类的书，条目先按原来的读取顺序（先分类顺序、再条目顺序、没分类的在最后）重新编号，
// 再把所有条目的分类字段清空，最后把分类表里的行全部删掉。表和字段本身这一步还在，下一个版本再删。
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

// 数据库版本从 14 升到 15：把世界书的「条目分类」旧表和旧字段彻底删掉。
// 分类表 worldbook_categories 整张删掉（连它的索引一起）；条目表去掉 categoryId 这一列和它的索引，
// 做法是照新样子建一张新表、把条目原样抄过去、再删掉旧表，条目的编号、标题、正文、顺序、注入数字都不变。
// 建表语句必须和 data/db/worldbook/WorldbookEntities.kt 里的条目完全对得上，实体改了这里要一起改。
// 世界书、挂载、预设、聊天记录都不碰。
val MIGRATION_14_15 = object : Migration(14, 15) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP INDEX IF EXISTS `index_worldbook_entries_worldbookId_sortOrder`")
        db.execSQL("DROP INDEX IF EXISTS `index_worldbook_entries_categoryId`")
        db.execSQL("ALTER TABLE `worldbook_entries` RENAME TO `worldbook_entries_old`")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `worldbook_entries` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`worldbookId` INTEGER NOT NULL, " +
                "`title` TEXT NOT NULL, " +
                "`body` TEXT NOT NULL, " +
                "`enabled` INTEGER NOT NULL, " +
                "`sortOrder` INTEGER NOT NULL, " +
                "`scope` INTEGER NOT NULL, " +
                "`bindIds` TEXT NOT NULL, " +
                "`triggerMode` INTEGER NOT NULL, " +
                "`keywords` TEXT NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, " +
                "`injectOrder` INTEGER NOT NULL DEFAULT 100)",
        )
        db.execSQL(
            "INSERT INTO `worldbook_entries` (id, worldbookId, title, body, enabled, sortOrder, scope, bindIds, triggerMode, keywords, createdAt, updatedAt, injectOrder) " +
                "SELECT id, worldbookId, title, body, enabled, sortOrder, scope, bindIds, triggerMode, keywords, createdAt, updatedAt, injectOrder " +
                "FROM `worldbook_entries_old`",
        )
        db.execSQL("DROP TABLE `worldbook_entries_old`")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_worldbook_entries_worldbookId_sortOrder` " +
                "ON `worldbook_entries` (`worldbookId`, `sortOrder`)",
        )
        db.execSQL("DROP TABLE IF EXISTS `worldbook_categories`")
    }
}
