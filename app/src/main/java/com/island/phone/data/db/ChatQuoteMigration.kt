package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 数据库版本从 19 升到 20（P9-1b 第二批）：消息表多一列 quotedId，记这条消息引用了哪一条。
// 只加一列，原有消息一条不动，没引用的都是 0。
val MIGRATION_19_20 = object : Migration(19, 20) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `messages` ADD COLUMN `quotedId` INTEGER NOT NULL DEFAULT 0")
    }
}
