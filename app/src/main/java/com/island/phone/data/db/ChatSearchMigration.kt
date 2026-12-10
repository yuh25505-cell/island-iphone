package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.island.phone.core.text.CjkBigramTokenizer

// 数据库版本从 20 升到 21（P9-1b 第三批）：新建聊天搜索索引表，并把已有的文字消息补进索引。
val MIGRATION_20_21 = object : Migration(20, 21) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `chat_search_index` (`messageId` INTEGER NOT NULL, " +
                "`conversationId` INTEGER NOT NULL, `gram` TEXT NOT NULL, PRIMARY KEY(`messageId`, `gram`))",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_chat_search_index_conversationId_gram` " +
                "ON `chat_search_index` (`conversationId`, `gram`)",
        )
        db.query(
            "SELECT `id`, `conversationId`, `content` FROM `messages` " +
                "WHERE `kind` = ${MessageKind.TEXT} AND `conversationId` != 0",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val conversationId = cursor.getLong(1)
                val content = cursor.getString(2) ?: continue
                for (gram in CjkBigramTokenizer.tokens(content).distinct()) {
                    db.execSQL(
                        "INSERT OR IGNORE INTO `chat_search_index` (`messageId`, `conversationId`, `gram`) " +
                            "VALUES (?, ?, ?)",
                        arrayOf<Any>(id, conversationId, gram),
                    )
                }
            }
        }
    }
}
