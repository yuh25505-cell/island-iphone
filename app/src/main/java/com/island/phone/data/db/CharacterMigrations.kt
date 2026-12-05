package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 数据库版本从 4 升到 5：只新增角色表和我的人设表，不碰聊天消息表、记忆表和预设表，原来的数据一条不会动。
// 这里的建表语句必须和 data/db/character/ 里的实体完全对得上（列名、类型、是否允许空、索引名），实体改了这里要一起改。
// 这一步建出来的角色表是中间样子，后面 5 升 6 会重建它，所以不用和最新的实体完全一样。
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `characters` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, " +
                "`avatarPath` TEXT, " +
                "`persona` TEXT NOT NULL, " +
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

// 数据库版本从 5 升到 6：
// 1. 角色表加上「所属角色」列（SQLite 老版本不能直接改列，所以重建表再把其余资料原样搬过去）；
// 2. 新增关系表（角色、NPC、我的人设之间的关系设定）。
// 已经装过第 5 版的手机，角色表里多出来的一列旧数据在这一步被丢掉，其余资料原样保留。
// 聊天消息表、记忆表、预设表都不碰。建表语句必须和 data/db/character/ 里的实体完全对得上。
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `characters_new` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, " +
                "`avatarPath` TEXT, " +
                "`persona` TEXT NOT NULL, " +
                "`relationship` TEXT NOT NULL, " +
                "`isNpc` INTEGER NOT NULL, " +
                "`ownerId` INTEGER, " +
                "`lifeStageSummary` TEXT NOT NULL, " +
                "`lifeStageEdited` INTEGER NOT NULL, " +
                "`cardVersion` INTEGER NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL)",
        )
        db.execSQL(
            "INSERT INTO `characters_new` (`id`, `name`, `avatarPath`, `persona`, `relationship`, `isNpc`, " +
                "`ownerId`, `lifeStageSummary`, `lifeStageEdited`, `cardVersion`, `createdAt`, `updatedAt`) " +
                "SELECT `id`, `name`, `avatarPath`, `persona`, `relationship`, `isNpc`, NULL, " +
                "`lifeStageSummary`, `lifeStageEdited`, `cardVersion`, `createdAt`, `updatedAt` FROM `characters`",
        )
        db.execSQL("DROP TABLE `characters`")
        db.execSQL("ALTER TABLE `characters_new` RENAME TO `characters`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_characters_name` ON `characters` (`name`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_characters_isNpc` ON `characters` (`isNpc`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_characters_ownerId` ON `characters` (`ownerId`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `character_relations` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`aKind` INTEGER NOT NULL, " +
                "`aId` INTEGER NOT NULL, " +
                "`bKind` INTEGER NOT NULL, " +
                "`bId` INTEGER NOT NULL, " +
                "`label` TEXT NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL)",
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_character_relations_aKind_aId_bKind_bId` " +
                "ON `character_relations` (`aKind`, `aId`, `bKind`, `bId`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_character_relations_bKind_bId` " +
                "ON `character_relations` (`bKind`, `bId`)",
        )
    }
}

// 数据库版本从 6 升到 7：
// 1. 新增「NPC 绑定角色」表，一个 NPC 可以绑多个角色；原来角色表里「所属角色」那一列记的一个角色，原样搬进新表；
// 2. 角色表去掉「所属角色」列（重建表，其余资料原样搬过去）。
// 聊天消息表、记忆表、预设表、关系表都不碰。建表语句必须和 data/db/character/ 里的实体完全对得上。
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `npc_bindings` (" +
                "`npcId` INTEGER NOT NULL, " +
                "`roleId` INTEGER NOT NULL, " +
                "PRIMARY KEY(`npcId`, `roleId`))",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_npc_bindings_roleId` ON `npc_bindings` (`roleId`)")
        db.execSQL(
            "INSERT OR IGNORE INTO `npc_bindings` (`npcId`, `roleId`) " +
                "SELECT n.`id`, n.`ownerId` FROM `characters` n " +
                "INNER JOIN `characters` r ON r.`id` = n.`ownerId` AND r.`isNpc` = 0 " +
                "WHERE n.`isNpc` = 1 AND n.`ownerId` IS NOT NULL",
        )

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `characters_new` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, " +
                "`avatarPath` TEXT, " +
                "`persona` TEXT NOT NULL, " +
                "`relationship` TEXT NOT NULL, " +
                "`isNpc` INTEGER NOT NULL, " +
                "`lifeStageSummary` TEXT NOT NULL, " +
                "`lifeStageEdited` INTEGER NOT NULL, " +
                "`cardVersion` INTEGER NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL)",
        )
        db.execSQL(
            "INSERT INTO `characters_new` (`id`, `name`, `avatarPath`, `persona`, `relationship`, `isNpc`, " +
                "`lifeStageSummary`, `lifeStageEdited`, `cardVersion`, `createdAt`, `updatedAt`) " +
                "SELECT `id`, `name`, `avatarPath`, `persona`, `relationship`, `isNpc`, " +
                "`lifeStageSummary`, `lifeStageEdited`, `cardVersion`, `createdAt`, `updatedAt` FROM `characters`",
        )
        db.execSQL("DROP TABLE `characters`")
        db.execSQL("ALTER TABLE `characters_new` RENAME TO `characters`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_characters_name` ON `characters` (`name`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_characters_isNpc` ON `characters` (`isNpc`)")
    }
}
