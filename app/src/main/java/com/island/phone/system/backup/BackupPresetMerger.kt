package com.island.phone.system.backup

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import com.island.phone.data.db.preset.MountOwner

// 把备份里的预设和世界书挂载合并进现有数据。
// 规则：
// 1. 同一套预设 = 场景、名字、是否官方都一样。
// 2. 同一套里同一个条目（稳定编号相同）：你改过正文的永远不被覆盖；现有的没改过、备份里改过，才采用备份的正文（现有正文先存进历史）。
// 3. 现有没有的条目、没有的预设整套加进来；同一场景已经有使用中的预设时，新加的不抢「使用中」。
// 4. 挂载按「场景、对象、位置、世界书」去重，现有的优先。备份里的世界书编号要先换成现有的新编号（worldbookIdMap，
//    来自 BackupWorldbookMerger）；换不到的（备份里没有这本书）、指向现在已经不存在的角色或人设的挂载，都不加进来。
internal object BackupPresetMerger {

    fun merge(db: SupportSQLiteDatabase, worldbookIdMap: Map<Long, Long>) {
        db.query("SELECT * FROM backup.preset_profiles ORDER BY id").use { c ->
            while (c.moveToNext()) {
                val backupId = c.long("id")
                val mainId = db.query(
                    "SELECT id FROM preset_profiles WHERE scene = ? AND name = ? AND official = ? LIMIT 1",
                    arrayOf<Any>(c.str("scene"), c.str("name"), c.int("official")),
                ).use { if (it.moveToFirst()) it.getLong(0) else null }
                if (mainId == null) addProfile(db, c, backupId) else mergeItems(db, backupId, mainId)
            }
        }
        mergeMounts(db, worldbookIdMap)
    }

    private fun mergeMounts(db: SupportSQLiteDatabase, worldbookIdMap: Map<Long, Long>) {
        db.query(
            "SELECT scene, ownerType, ownerId, slot, worldbookId, enabled, sortNo FROM backup.worldbook_mounts",
        ).use { c ->
            while (c.moveToNext()) {
                val worldbookId = worldbookIdMap[c.long("worldbookId")] ?: continue
                val ownerType = c.int("ownerType")
                val ownerId = c.long("ownerId")
                if (ownerType == MountOwner.CHARACTER &&
                    !db.exists("SELECT COUNT(*) FROM characters WHERE id = ?", ownerId)
                ) {
                    continue
                }
                if (ownerType == MountOwner.USER_PERSONA &&
                    !db.exists("SELECT COUNT(*) FROM user_personas WHERE id = ?", ownerId)
                ) {
                    continue
                }
                db.execSQL(
                    "INSERT OR IGNORE INTO worldbook_mounts (scene, ownerType, ownerId, slot, worldbookId, enabled, sortNo) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?)",
                    arrayOf<Any>(
                        c.str("scene"),
                        ownerType,
                        ownerId,
                        c.int("slot"),
                        worldbookId,
                        c.int("enabled"),
                        c.int("sortNo"),
                    ),
                )
            }
        }
    }

    private fun addProfile(db: SupportSQLiteDatabase, c: Cursor, backupId: Long) {
        val values = c.toValues(skip = setOf("id"))
        val inUseElsewhere = db.exists("SELECT COUNT(*) FROM preset_profiles WHERE scene = ? AND inUse = 1", c.str("scene"))
        if (inUseElsewhere) values.put("inUse", 0)
        val newId = db.insertOrThrow("preset_profiles", values)
        db.query(
            "SELECT * FROM backup.preset_items WHERE presetId = ? ORDER BY sortOrder, id",
            arrayOf<Any>(backupId),
        ).use { items ->
            while (items.moveToNext()) copyItem(db, items, newId)
        }
    }

    private fun mergeItems(db: SupportSQLiteDatabase, backupId: Long, mainId: Long) {
        db.query(
            "SELECT * FROM backup.preset_items WHERE presetId = ? ORDER BY sortOrder, id",
            arrayOf<Any>(backupId),
        ).use { items ->
            while (items.moveToNext()) {
                val code = items.str("stableCode")
                val current = db.query(
                    "SELECT id, body, defaultBody FROM preset_items WHERE presetId = ? AND stableCode = ?",
                    arrayOf<Any>(mainId, code),
                ).use { if (it.moveToFirst()) Triple(it.getLong(0), it.getString(1) ?: "", it.getString(2) ?: "") else null }
                if (current == null) {
                    copyItem(db, items, mainId)
                    continue
                }
                val backupBody = items.str("body")
                if (backupBody == current.second) continue
                val backupEdited = backupBody != items.str("defaultBody")
                val mainEdited = current.second != current.third
                if (backupEdited && !mainEdited) adoptBody(db, current.first, current.second, backupBody)
            }
        }
    }

    // 采用备份的正文：现有正文先存进历史（只留最近 5 个），条目版本加一
    private fun adoptBody(db: SupportSQLiteDatabase, itemId: Long, oldBody: String, newBody: String) {
        val versionNo = db.query("SELECT version FROM preset_items WHERE id = ?", arrayOf<Any>(itemId))
            .use { if (it.moveToFirst()) it.getInt(0) else 1 }
        db.execSQL(
            "INSERT INTO preset_item_versions (itemId, versionNo, body, savedAt) VALUES (?, ?, ?, ?)",
            arrayOf<Any>(itemId, versionNo, oldBody, System.currentTimeMillis()),
        )
        db.execSQL(
            "DELETE FROM preset_item_versions WHERE itemId = ? AND id NOT IN " +
                "(SELECT id FROM preset_item_versions WHERE itemId = ? ORDER BY id DESC LIMIT 5)",
            arrayOf<Any>(itemId, itemId),
        )
        db.execSQL(
            "UPDATE preset_items SET body = ?, version = version + 1 WHERE id = ?",
            arrayOf<Any>(newBody, itemId),
        )
    }

    private fun copyItem(db: SupportSQLiteDatabase, c: Cursor, newPresetId: Long) {
        val oldItemId = c.long("id")
        val values = c.toValues(skip = setOf("id"))
        values.put("presetId", newPresetId)
        val newItemId = db.insertOrThrow("preset_items", values)
        db.query(
            "SELECT * FROM backup.preset_item_versions WHERE itemId = ? ORDER BY id",
            arrayOf<Any>(oldItemId),
        ).use { versions ->
            while (versions.moveToNext()) {
                val v = versions.toValues(skip = setOf("id"))
                v.put("itemId", newItemId)
                db.insertOrThrow("preset_item_versions", v)
            }
        }
    }
}
