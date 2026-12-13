package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 数据库版本从 23 升到 24（P9-1j 私聊设置·表情包范围）：会话设置表加两列。
// stickerMode：0 全部表情包都能发（默认）、1 只能发选中的分组、2 不发表情包；stickerGroups：选中的分组编号，用逗号隔开，0 表示未分组。
// 只加列，原有设置一条不动，旧会话都是「全部都能发」
val MIGRATION_23_24 = object : Migration(23, 24) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `chat_settings` ADD COLUMN `stickerMode` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `chat_settings` ADD COLUMN `stickerGroups` TEXT NOT NULL DEFAULT ''")
    }
}
