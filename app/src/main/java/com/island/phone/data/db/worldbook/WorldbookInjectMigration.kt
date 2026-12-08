package com.island.phone.data.db.worldbook

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 给世界书条目表加「注入数字」一列，原有的条目都是 100（默认值），读取顺序和以前完全一样
val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE worldbook_entries ADD COLUMN injectOrder INTEGER NOT NULL DEFAULT 100")
    }
}
