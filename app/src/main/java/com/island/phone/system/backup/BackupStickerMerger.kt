package com.island.phone.system.backup

import androidx.sqlite.db.SupportSQLiteDatabase

// 合并导入里「表情包分组、表情包」这一块。调用方已经把备份附加成 backup，并且开好了事务。
// 分组按名字合并；表情包按文件名或来源去重，名字撞了的跳过；图片文件由调用方整体复制
internal object BackupStickerMerger {
    fun merge(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT OR IGNORE INTO main.sticker_groups (name, sortOrder, createdAt) " +
                "SELECT b.name, b.sortOrder + 1000, b.createdAt FROM backup.sticker_groups b",
        )
        db.execSQL(
            "INSERT OR IGNORE INTO main.stickers (groupId, name, fileName, description, sourceKey, createdAt, lastUsedAt) " +
                "SELECT COALESCE(mg.id, 0), b.name, b.fileName, b.description, b.sourceKey, b.createdAt, b.lastUsedAt " +
                "FROM backup.stickers b " +
                "LEFT JOIN backup.sticker_groups bg ON bg.id = b.groupId " +
                "LEFT JOIN main.sticker_groups mg ON mg.name = bg.name " +
                "WHERE NOT EXISTS (SELECT 1 FROM main.stickers m WHERE m.fileName = b.fileName " +
                "OR (b.sourceKey != '' AND m.sourceKey = b.sourceKey))",
        )
    }
}
