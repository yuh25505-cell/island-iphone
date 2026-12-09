package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 数据库版本从 18 升到 19（P9-1a）：
// ① 新建会话表和会话设置表；② 消息表多两列：所属会话 conversationId、会话内递增序号 seq，再加一个按它们查的索引。
// 旧消息不迁移，直接清掉（聊天页还没做，没有真实聊天数据）；其他表一概不动。
val MIGRATION_18_19 = object : Migration(18, 19) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `conversations` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`type` INTEGER NOT NULL, " +
                "`targetId` INTEGER NOT NULL, " +
                "`pinned` INTEGER NOT NULL, " +
                "`pinnedAt` INTEGER NOT NULL, " +
                "`lastMessageId` INTEGER NOT NULL, " +
                "`lastPreview` TEXT NOT NULL, " +
                "`lastActiveAt` INTEGER NOT NULL, " +
                "`unreadCount` INTEGER NOT NULL, " +
                "`createdAt` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_conversations_type_targetId` ON `conversations` (`type`, `targetId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_conversations_pinned_lastActiveAt` ON `conversations` (`pinned`, `lastActiveAt`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `chat_settings` (" +
                "`conversationId` INTEGER NOT NULL, " +
                "`contextCount` INTEGER, " +
                "`writeMemory` INTEGER NOT NULL, " +
                "`autoReply` INTEGER NOT NULL, " +
                "`autoReplySeconds` INTEGER, " +
                "`showSilentThought` INTEGER NOT NULL, " +
                "PRIMARY KEY(`conversationId`))",
        )
        db.execSQL("DELETE FROM messages")
        db.execSQL("ALTER TABLE `messages` ADD COLUMN `conversationId` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `messages` ADD COLUMN `seq` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_conversationId_seq` ON `messages` (`conversationId`, `seq`)")
    }
}
