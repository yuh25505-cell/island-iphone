package com.island.phone.system.backup

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

// 把备份里的角色、NPC、我的人设合并进现有数据。要在合并记忆之前先做，因为记忆、授权、挂载都靠角色编号找人。
// 规则：
// 1. 角色编号保持原样，不重新编号（记忆、聊天、挂载里记的都是这个编号）。
// 2. 现有没有这个编号、并且名字没被别的角色或人设占用：整个加进来。
// 3. 现有有这个编号、名字也一样：备份的修改时间更新才采用备份的资料；你手动改过的人生阶段摘要永远不被覆盖。
// 4. 现有有这个编号、但名字不一样（是另一个人）：跳过，不覆盖。
// 5. 我的人设同理；加进来的人设不抢「正在使用」，现有一个都没有正在使用的才补一个。
internal object BackupCharacterMerger {

    fun merge(db: SupportSQLiteDatabase) {
        val q: Query = { db.query(it) }
        if (!tableExists(q, "backup.", "characters") || !tableExists(q, "backup.", "user_personas")) return
        mergeCharacters(db)
        mergePersonas(db)
        ensureCurrentPersona(db)
    }

    private fun mergeCharacters(db: SupportSQLiteDatabase) {
        db.query("SELECT * FROM backup.characters ORDER BY id").use { c ->
            while (c.moveToNext()) {
                val id = c.long("id")
                val name = c.str("name")
                val mainName = db.query("SELECT name FROM characters WHERE id = ?", arrayOf<Any>(id))
                    .use { if (it.moveToFirst()) it.getString(0) ?: "" else null }
                if (mainName == null) {
                    if (!nameUsed(db, name)) db.insertOrThrow("characters", c.toValues())
                } else if (mainName.equals(name, ignoreCase = true)) {
                    adoptCharacter(db, c, id)
                }
            }
        }
    }

    private fun adoptCharacter(db: SupportSQLiteDatabase, backup: android.database.Cursor, id: Long) {
        var mainUpdated = 0L
        var mainVersion = 1
        var mainLifeEdited = false
        val found = db.query(
            "SELECT updatedAt, cardVersion, lifeStageEdited FROM characters WHERE id = ?",
            arrayOf<Any>(id),
        ).use {
            if (it.moveToFirst()) {
                mainUpdated = it.getLong(0)
                mainVersion = it.getInt(1)
                mainLifeEdited = it.getInt(2) != 0
                true
            } else {
                false
            }
        }
        if (!found || backup.long("updatedAt") <= mainUpdated) return

        val skip = HashSet<String>()
        skip.add("id")
        skip.add("createdAt")
        skip.add("cardVersion")
        if (mainLifeEdited) {
            skip.add("lifeStageSummary")
            skip.add("lifeStageEdited")
        }
        val values: ContentValues = backup.toValues(skip = skip)
        values.put("cardVersion", maxOf(mainVersion, backup.int("cardVersion")) + 1)
        db.update("characters", SQLiteDatabase.CONFLICT_NONE, values, "id = ?", arrayOf<Any>(id))
    }

    private fun mergePersonas(db: SupportSQLiteDatabase) {
        db.query("SELECT * FROM backup.user_personas ORDER BY id").use { c ->
            while (c.moveToNext()) {
                val id = c.long("id")
                val name = c.str("name")
                val mainName = db.query("SELECT name FROM user_personas WHERE id = ?", arrayOf<Any>(id))
                    .use { if (it.moveToFirst()) it.getString(0) ?: "" else null }
                if (mainName == null) {
                    if (!nameUsed(db, name)) {
                        val values = c.toValues()
                        values.put("isCurrent", 0)
                        db.insertOrThrow("user_personas", values)
                    }
                } else if (mainName.equals(name, ignoreCase = true)) {
                    adoptPersona(db, c, id)
                }
            }
        }
    }

    private fun adoptPersona(db: SupportSQLiteDatabase, backup: android.database.Cursor, id: Long) {
        val mainUpdated = db.query("SELECT updatedAt FROM user_personas WHERE id = ?", arrayOf<Any>(id))
            .use { if (it.moveToFirst()) it.getLong(0) else Long.MAX_VALUE }
        if (backup.long("updatedAt") <= mainUpdated) return
        val values = backup.toValues(skip = setOf("id", "createdAt", "isCurrent"))
        db.update("user_personas", SQLiteDatabase.CONFLICT_NONE, values, "id = ?", arrayOf<Any>(id))
    }

    // 现有一个正在使用的人设都没有时，把最近修改的那个设为正在使用
    private fun ensureCurrentPersona(db: SupportSQLiteDatabase) {
        if (db.exists("SELECT COUNT(*) FROM user_personas WHERE isCurrent = 1")) return
        val id = db.query("SELECT id FROM user_personas ORDER BY updatedAt DESC, id DESC LIMIT 1")
            .use { if (it.moveToFirst()) it.getLong(0) else null } ?: return
        db.execSQL("UPDATE user_personas SET isCurrent = 1 WHERE id = ?", arrayOf<Any>(id))
    }

    // 名字不分大小写，在角色、NPC、我的人设之间都不能重名
    private fun nameUsed(db: SupportSQLiteDatabase, name: String): Boolean =
        db.exists("SELECT COUNT(*) FROM characters WHERE name = ? COLLATE NOCASE", name) ||
            db.exists("SELECT COUNT(*) FROM user_personas WHERE name = ? COLLATE NOCASE", name)
}
