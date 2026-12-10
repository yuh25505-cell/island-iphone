package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 数据库版本从 21 升到 22（P9-1c 自动回复）：会话设置表加一列「到点时间」，重启软件后倒计时还在
val MIGRATION_21_22 = object : Migration(21, 22) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `chat_settings` ADD COLUMN `autoReplyDueAt` INTEGER")
    }
}
