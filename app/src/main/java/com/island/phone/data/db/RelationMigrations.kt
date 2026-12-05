package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 数据库版本从 7 升到 8：关系线变成有方向的。
// 1. 关系表加两列：关系类型（type）、是否虚线（dashed），原来的线都算「普通、实线」；
// 2. 原来一对人只存一条（不分先后），现在每个方向一条：给每条老关系补上反方向的一条，文字和原来一样，
//    所以升级后两个方向看到的内容和以前一致，之后可以分别改。
// 其余的表都不碰。加的列必须和 data/db/character/ 里的实体对得上。
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `character_relations` ADD COLUMN `type` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `character_relations` ADD COLUMN `dashed` INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "INSERT OR IGNORE INTO `character_relations` " +
                "(`aKind`, `aId`, `bKind`, `bId`, `label`, `createdAt`, `updatedAt`, `type`, `dashed`) " +
                "SELECT `bKind`, `bId`, `aKind`, `aId`, `label`, `createdAt`, `updatedAt`, 0, 0 " +
                "FROM `character_relations`",
        )
    }
}

// 数据库版本从 8 升到 9：只新增「关系网里每个人的位置」这一张表，其余的表一点都不碰。
// 建表语句必须和 data/db/character/RelationPositionEntity.kt 完全对得上。
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `relation_positions` (" +
                "`rootId` INTEGER NOT NULL, " +
                "`nodeKind` INTEGER NOT NULL, " +
                "`nodeId` INTEGER NOT NULL, " +
                "`x` REAL NOT NULL, " +
                "`y` REAL NOT NULL, " +
                "PRIMARY KEY(`rootId`, `nodeKind`, `nodeId`))",
        )
    }
}
