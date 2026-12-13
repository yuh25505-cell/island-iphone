package com.island.phone.system.backup

import androidx.sqlite.db.SupportSQLiteDatabase

// 合并导入里「角色、人设、记忆、世界书、预设、世界书挂载、表情包、钱包」这一块。调用方已经把备份附加成 backup，并且开好了事务；
// 中途出错会整体回滚，不会合并到一半。
// 角色和人设最先合并：记忆、授权、挂载都靠角色编号找人，角色没进来它们就找不到人。
// 世界书在预设和挂载之前合并：挂载记的是世界书编号，要先知道备份里的世界书在现有数据里的新编号。
// 不合并的表：memory_tasks、memory_recall_receipts、memory_watermarks、prompt_snapshots（都是这台手机自己的运行记录，换了机器没有意义）。
internal object BackupMerger {

    fun mergeStructured(db: SupportSQLiteDatabase, skipProblems: Boolean) {
        BackupCharacterMerger.merge(db)
        var badGrants: Set<Long> = emptySet()
        var badEmbeddings: Set<Long> = emptySet()
        if (skipProblems) {
            val q: Query = { db.query(it) }
            val issues = BackupChecks.badGrants(q, "backup.", BackupChecks.characterIds(q, "main."))
            badGrants = issues.unknownApp + issues.missingOwner
            badEmbeddings = BackupChecks.badEmbeddingIds(q)
        }
        BackupMemoryMerger.merge(db, badEmbeddings, badGrants)
        val worldbookIds = BackupWorldbookMerger.merge(db)
        BackupPresetMerger.merge(db, worldbookIds)
        BackupStickerMerger.merge(db)
        BackupWalletMerger.merge(db)
    }
}
