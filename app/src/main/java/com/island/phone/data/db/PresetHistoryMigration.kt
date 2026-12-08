package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 数据库版本从 12 升到 13：预设条目的「历史」功能整个取消，把存历史正文的表 preset_item_versions 删掉（连它的索引一起）。
// 其余的表一点都不碰，预设、条目、世界书、聊天记录都原样保留。
val MIGRATION_12_13 = object : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS `preset_item_versions`")
    }
}
