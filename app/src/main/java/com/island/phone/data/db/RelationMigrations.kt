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
