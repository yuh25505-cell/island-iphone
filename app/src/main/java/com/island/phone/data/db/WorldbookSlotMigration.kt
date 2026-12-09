package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 数据库版本从 15 升到 16：世界书的「位置」从挂载搬到条目自己身上。
// 1. 条目表加一列 slot（0 最高、1 前、2 中、3 后）。原来位置是挂载时选的：每个条目沿用它所在那本书挂过的最靠前的位置，这本书没挂过的放「前」。
// 2. 挂载不再分位置：同一个场景、对象、世界书只留一条（留编号最小的），位置一律记成 0。
// 条目的编号、标题、正文、顺序、注入数字，世界书本身、预设、聊天记录都不碰。
val MIGRATION_15_16 = object : Migration(15, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `worldbook_entries` ADD COLUMN `slot` INTEGER NOT NULL DEFAULT 1")
        db.execSQL(
            "UPDATE worldbook_entries SET slot = COALESCE(" +
                "(SELECT MIN(m.slot) FROM worldbook_mounts m WHERE m.worldbookId = worldbook_entries.worldbookId), 1)",
        )
        db.execSQL(
            "DELETE FROM worldbook_mounts WHERE id NOT IN (" +
                "SELECT MIN(id) FROM worldbook_mounts GROUP BY scene, ownerType, ownerId, worldbookId)",
        )
        db.execSQL("UPDATE worldbook_mounts SET slot = 0")
    }
}
