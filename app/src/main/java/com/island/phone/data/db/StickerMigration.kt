package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 数据库版本从 22 升到 23（P9-1d）：新建表情包分组表和表情包表
val MIGRATION_22_23 = object : Migration(22, 23) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sticker_groups` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sticker_groups_name` ON `sticker_groups` (`name`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `stickers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`groupId` INTEGER NOT NULL, `name` TEXT NOT NULL, `fileName` TEXT NOT NULL, " +
                "`description` TEXT NOT NULL, `sourceKey` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "`lastUsedAt` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_stickers_name` ON `stickers` (`name`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_stickers_groupId` ON `stickers` (`groupId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_stickers_sourceKey` ON `stickers` (`sourceKey`)")
    }
}
