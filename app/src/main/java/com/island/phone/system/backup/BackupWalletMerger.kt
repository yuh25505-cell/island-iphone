package com.island.phone.system.backup

import androidx.sqlite.db.SupportSQLiteDatabase

// 合并导入里的钱包：按名字把备份里的人设、角色对到现在的编号，缺的流水和来源补进来，再按流水重算余额
internal object BackupWalletMerger {

    fun merge(db: SupportSQLiteDatabase) {
        // 旧版备份里没有这种结构的钱包，直接跳过
        val hasWallet = db.query(
            "SELECT COUNT(*) FROM backup.sqlite_master WHERE type = 'table' AND name = 'wallet_sources'",
        ).use { it.moveToFirst() && it.getInt(0) > 0 }
        if (!hasWallet) return
        mergeOwner(db, 0, "user_personas")
        mergeOwner(db, 1, "characters")
        db.execSQL(
            "UPDATE wallet_accounts SET balanceCents = (SELECT COALESCE(SUM(f.amountCents), 0) FROM wallet_flows f " +
                "WHERE f.ownerType = wallet_accounts.ownerType AND f.ownerId = wallet_accounts.ownerId)",
        )
    }

    private fun mergeOwner(db: SupportSQLiteDatabase, type: Int, table: String) {
        fun from(source: String) = "FROM backup.$source b JOIN backup.$table bo ON bo.id = b.ownerId " +
            "JOIN main.$table m ON m.name = bo.name COLLATE NOCASE WHERE b.ownerType = $type"
        db.execSQL(
            "INSERT OR IGNORE INTO wallet_accounts (ownerType, ownerId, balanceCents, payHash, paySalt, economy) " +
                "SELECT b.ownerType, m.id, b.balanceCents, b.payHash, b.paySalt, b.economy " + from("wallet_accounts"),
        )
        db.execSQL(
            "INSERT INTO wallet_flows (ownerType, ownerId, amountCents, kind, peerName, peerAvatar, status, note, createdAt) " +
                "SELECT b.ownerType, m.id, b.amountCents, b.kind, b.peerName, b.peerAvatar, b.status, b.note, b.createdAt " +
                from("wallet_flows") + " AND NOT EXISTS (SELECT 1 FROM main.wallet_flows f WHERE f.ownerType = b.ownerType " +
                "AND f.ownerId = m.id AND f.createdAt = b.createdAt AND f.amountCents = b.amountCents " +
                "AND f.peerName = b.peerName AND f.note = b.note)",
        )
        db.execSQL(
            "INSERT INTO wallet_sources (ownerType, ownerId, name, amountCents, cycle, createdAt) " +
                "SELECT b.ownerType, m.id, b.name, b.amountCents, b.cycle, b.createdAt " +
                from("wallet_sources") + " AND NOT EXISTS (SELECT 1 FROM main.wallet_sources s WHERE s.ownerType = b.ownerType " +
                "AND s.ownerId = m.id AND s.name = b.name AND s.amountCents = b.amountCents AND s.cycle = b.cycle)",
        )
    }
}
