package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 数据库版本从 15 升到 16：世界书的「位置」从挂载搬到条目自己身上。
// 条目表加一列 slot（0 最高、1 前、2 中、3 后），老条目一律放「前」。
// 老的挂载记录是按位置存的，软件还没有对外开放，直接清掉，不做迁移（开发计划第 5 条）：挂载表整张清空，以后的挂载不再分位置。
// 世界书、条目的标题正文顺序、预设、聊天记录都不碰。
val MIGRATION_15_16 = object : Migration(15, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `worldbook_entries` ADD COLUMN `slot` INTEGER NOT NULL DEFAULT 1")
        db.execSQL("DELETE FROM worldbook_mounts")
    }
}
