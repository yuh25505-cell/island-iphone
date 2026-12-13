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

// 26 升到 27：钱包按人设、角色分开。旧的钱包数据直接清掉，不迁移
val MIGRATION_26_27 = object : Migration(26, 27) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS `wallet_accounts`")
        db.execSQL("DROP TABLE IF EXISTS `wallet_flows`")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `wallet_accounts` (`ownerType` INTEGER NOT NULL, `ownerId` INTEGER NOT NULL, " +
                "`balanceCents` INTEGER NOT NULL, `payHash` TEXT NOT NULL, `paySalt` TEXT NOT NULL, `economy` TEXT NOT NULL, " +
                "PRIMARY KEY(`ownerType`, `ownerId`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `wallet_flows` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`ownerType` INTEGER NOT NULL, `ownerId` INTEGER NOT NULL, `amountCents` INTEGER NOT NULL, " +
                "`kind` INTEGER NOT NULL, `peerName` TEXT NOT NULL, `peerAvatar` TEXT NOT NULL, " +
                "`status` INTEGER NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_wallet_flows_ownerType_ownerId_createdAt` ON `wallet_flows` (`ownerType`, `ownerId`, `createdAt`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `wallet_sources` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`ownerType` INTEGER NOT NULL, `ownerId` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
                "`amountCents` INTEGER NOT NULL, `cycle` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_wallet_sources_ownerType_ownerId` ON `wallet_sources` (`ownerType`, `ownerId`)")
    }
}
