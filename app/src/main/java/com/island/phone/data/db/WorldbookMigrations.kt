package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 数据库版本从 9 升到 10：只新增世界书、分类、条目这三张表，其余的表一点都不碰，原来的数据一条不会动。
// 建表语句必须和 data/db/worldbook/WorldbookEntities.kt 完全对得上（列名、类型、是否允许空、索引名），实体改了这里要一起改。
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `worldbooks` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, " +
                "`enabled` INTEGER NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_worldbooks_name` ON `worldbooks` (`name`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `worldbook_categories` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`worldbookId` INTEGER NOT NULL, " +
                "`name` TEXT NOT NULL, " +
                "`sortOrder` INTEGER NOT NULL)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_worldbook_categories_worldbookId_sortOrder` " +
                "ON `worldbook_categories` (`worldbookId`, `sortOrder`)",
        )

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `worldbook_entries` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`worldbookId` INTEGER NOT NULL, " +
                "`categoryId` INTEGER, " +
                "`title` TEXT NOT NULL, " +
                "`body` TEXT NOT NULL, " +
                "`enabled` INTEGER NOT NULL, " +
                "`sortOrder` INTEGER NOT NULL, " +
                "`scope` INTEGER NOT NULL, " +
                "`bindIds` TEXT NOT NULL, " +
                "`triggerMode` INTEGER NOT NULL, " +
                "`keywords` TEXT NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_worldbook_entries_worldbookId_sortOrder` " +
                "ON `worldbook_entries` (`worldbookId`, `sortOrder`)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_worldbook_entries_categoryId` ON `worldbook_entries` (`categoryId`)")
    }
}
