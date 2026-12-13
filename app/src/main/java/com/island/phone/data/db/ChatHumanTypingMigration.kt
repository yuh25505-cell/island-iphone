package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 数据库版本从 24 升到 25（私聊设置·模拟真人打字速度）：会话设置表加一列 humanTyping，默认开
val MIGRATION_24_25 = object : Migration(24, 25) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `chat_settings` ADD COLUMN `humanTyping` INTEGER NOT NULL DEFAULT 1")
    }
}
