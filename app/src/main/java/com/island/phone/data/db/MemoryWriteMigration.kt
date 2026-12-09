package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 数据库版本从 16 升到 17：记忆表多六列，存校验那一步算出来、原来没地方放的东西：
// 感受（feeling）、事件时间的依据（timeBasis）、认不出的日期原话（rawTimeText）、
// 待关联约定（needsCalendarLink）、约定内容（commitmentData）、不确定的地方（uncertainty）。
// 老记忆这六项都是空的（依据空字符串、待关联约定 0），其他数据一概不动。
val MIGRATION_16_17 = object : Migration(16, 17) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `memory_records` ADD COLUMN `feeling` TEXT")
        db.execSQL("ALTER TABLE `memory_records` ADD COLUMN `timeBasis` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `memory_records` ADD COLUMN `rawTimeText` TEXT")
        db.execSQL("ALTER TABLE `memory_records` ADD COLUMN `needsCalendarLink` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `memory_records` ADD COLUMN `commitmentData` TEXT")
        db.execSQL("ALTER TABLE `memory_records` ADD COLUMN `uncertainty` TEXT")
    }
}
