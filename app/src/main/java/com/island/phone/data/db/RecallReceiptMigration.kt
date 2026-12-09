package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 数据库版本从 17 升到 18：召回回执表多两列，检索调试页要显示：
// 本轮查询词（queryText）、场景（sceneId）。老回执这两项是空字符串，其他数据一概不动。
val MIGRATION_17_18 = object : Migration(17, 18) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `memory_recall_receipts` ADD COLUMN `queryText` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `memory_recall_receipts` ADD COLUMN `sceneId` TEXT NOT NULL DEFAULT ''")
    }
}
