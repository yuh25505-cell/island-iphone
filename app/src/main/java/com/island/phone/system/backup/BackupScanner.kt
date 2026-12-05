package com.island.phone.system.backup

import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

// 导入前扫描一遍备份：数出记忆、预设、挂载各有多少，并找出问题。只读，不改任何数据。
internal object BackupScanner {

    // 合并用：备份已经附加成 backup，并且调用方已经开了事务
    fun scanAttached(db: SupportSQLiteDatabase): BackupPreview {
        val q: Query = { db.query(it) }
        // 合并时备份里的角色会一起加进来，所以授权只要在现有或备份的角色里找得到人就不算问题
        val mainCharacters = BackupChecks.characterIds(q, "main.")
        val backupCharacters = BackupChecks.characterIds(q, "backup.")
        val characters = if (mainCharacters == null) null else mainCharacters + (backupCharacters ?: emptySet())
        val grants = BackupChecks.badGrants(q, "backup.", characters)
        val vectors = BackupChecks.badEmbeddingIds(q).size
        val conflicts = count(
            q,
            "SELECT COUNT(*) FROM backup.memory_records b JOIN main.memory_records m ON m.id = b.id " +
                "WHERE NOT (m.ownerScope = b.ownerScope AND m.ownerId = b.ownerId " +
                "AND m.sourceApp = b.sourceApp AND m.recordedAt = b.recordedAt)",
        )
        return build(q, "backup.", conflicts, grants, vectors)
    }

    // 覆盖用：备份文件单独打开检查
    fun scanStandalone(path: String): BackupPreview {
        val sdb = SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY)
        try {
            val q: Query = { sdb.rawQuery(it, null) }
            val grants = BackupChecks.badGrants(q, "", BackupChecks.characterIds(q, ""))
            return build(q, "", 0, grants, 0)
        } finally {
            sdb.close()
        }
    }

    // 覆盖时选了「跳过」：把备份文件里有问题的授权先删掉，再整个换进去
    fun purgeBadGrants(path: String) {
        val sdb = SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            val q: Query = { sdb.rawQuery(it, null) }
            if (!tableExists(q, "", "memory_access_grants")) return
            val issues = BackupChecks.badGrants(q, "", BackupChecks.characterIds(q, ""))
            val ids = issues.unknownApp + issues.missingOwner
            if (ids.isEmpty()) return
            sdb.beginTransaction()
            try {
                ids.forEach { sdb.execSQL("DELETE FROM memory_access_grants WHERE id = ?", arrayOf<Any>(it)) }
                sdb.setTransactionSuccessful()
            } finally {
                sdb.endTransaction()
            }
            runCatching { sdb.disableWriteAheadLogging() }
        } finally {
            sdb.close()
        }
    }

    private fun build(q: Query, prefix: String, conflicts: Int, grants: GrantIssues, vectors: Int): BackupPreview {
        fun rows(table: String): Int =
            if (tableExists(q, prefix, table)) count(q, "SELECT COUNT(*) FROM $prefix$table") else 0

        val problems = ArrayList<BackupProblem>()
        if (grants.unknownApp.isNotEmpty()) problems.add(BackupProblem(ProblemKind.GRANT_UNKNOWN_APP, grants.unknownApp.size))
        if (grants.missingOwner.isNotEmpty()) problems.add(BackupProblem(ProblemKind.GRANT_MISSING_OWNER, grants.missingOwner.size))
        if (vectors > 0) problems.add(BackupProblem(ProblemKind.VECTOR_MISMATCH, vectors))
        return BackupPreview(
            memories = rows("memory_records"),
            presets = rows("preset_profiles"),
            mounts = rows("worldbook_mounts"),
            conflicts = conflicts,
            problems = problems,
        )
    }
}
