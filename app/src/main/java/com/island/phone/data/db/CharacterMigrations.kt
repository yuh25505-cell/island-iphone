package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 数据库版本从 4 升到 5：只新增角色表和我的人设表，不碰聊天消息表、记忆表和预设表，原来的数据一条不会动。
// 这里的建表语句必须和 data/db/character/ 里的实体完全对得上（列名、类型、是否允许空、索引名），实体改了这里要一起改。
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `characters` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, " +
                "`avatarPath` TEXT, " +
                "`persona` TEXT NOT NULL, " +
                "`tone` TEXT NOT NULL, " +
                "`relationship` TEXT NOT NULL, " +
                "`isNpc` INTEGER NOT NULL, " +
                "`lifeStageSummary` TEXT NOT NULL, " +
                "`lifeStageEdited` INTEGER NOT NULL, " +
                "`cardVersion` INTEGER NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_characters_name` ON `characters` (`name`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_characters_isNpc` ON `characters` (`isNpc`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `user_personas` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, " +
                "`avatarPath` TEXT, " +
                "`body` TEXT NOT NULL, " +
                "`isCurrent` INTEGER NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_personas_name` ON `user_personas` (`name`)")
    }
}
