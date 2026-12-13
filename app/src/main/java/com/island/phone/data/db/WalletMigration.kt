package com.island.phone.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 数据库版本从 25 升到 26（P9-1e 钱包）：新增钱包账户表和流水表，账户先建好一行，余额为 0
val MIGRATION_25_26 = object : Migration(25, 26) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `wallet_accounts` (`id` INTEGER NOT NULL, `balanceCents` INTEGER NOT NULL, PRIMARY KEY(`id`))")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `wallet_flows` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`amountCents` INTEGER NOT NULL, `kind` INTEGER NOT NULL, `peerName` TEXT NOT NULL, " +
                "`peerAvatar` TEXT NOT NULL, `status` INTEGER NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_wallet_flows_createdAt` ON `wallet_flows` (`createdAt`)")
        db.execSQL("INSERT OR IGNORE INTO `wallet_accounts` (`id`, `balanceCents`) VALUES (1, 0)")
    }
}
