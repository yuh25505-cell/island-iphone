package com.island.phone.system.backup

import androidx.sqlite.db.SupportSQLiteDatabase

// 合并导入里的钱包：备份里有、现在没有的流水补进来，再按全部流水重新算余额
internal object BackupWalletMerger {

    fun merge(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT INTO wallet_flows (amountCents, kind, peerName, peerAvatar, status, note, createdAt) " +
                "SELECT b.amountCents, b.kind, b.peerName, b.peerAvatar, b.status, b.note, b.createdAt " +
                "FROM backup.wallet_flows b WHERE NOT EXISTS (" +
                "SELECT 1 FROM main.wallet_flows f WHERE f.createdAt = b.createdAt " +
                "AND f.amountCents = b.amountCents AND f.kind = b.kind " +
                "AND f.peerName = b.peerName AND f.note = b.note)",
        )
        db.execSQL("INSERT OR IGNORE INTO wallet_accounts (id, balanceCents) VALUES (1, 0)")
        db.execSQL(
            "UPDATE wallet_accounts SET balanceCents = " +
                "(SELECT COALESCE(SUM(amountCents), 0) FROM wallet_flows) WHERE id = 1",
        )
    }
}
