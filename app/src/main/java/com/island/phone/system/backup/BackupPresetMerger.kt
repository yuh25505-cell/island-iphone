package com.island.phone.system.backup

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import com.island.phone.data.db.preset.MountOwner
import com.island.phone.data.preset.builtinOfficialSeed
import com.island.phone.data.worldbook.WorldbookSceneRules

// 把备份里的预设和世界书挂载合并进现有数据。
// 规则：
// 1. 同一套预设 = 场景、名字、是否官方都一样。
// 2. 同一套里同一个条目（稳定编号相同）：你改过正文的永远不被覆盖；现有的没改过、备份里改过，才采用备份的正文。
// 3. 备份里的官方条目，如果编号不在现在这个场景的官方清单里（已经取消的、旧编号的、不再属于这个场景的），不带进来，
//    免得和现在的官方条目重成两份；自己新增的条目（编号以 custom_ 开头或可以删除的）照常带进来。
//    没有官方预设的场景，条目全部照常带进来。
// 4. 现有没有的条目、没有的预设整套加进来；同一场景已经有使用中的预设时，新加的不抢「使用中」。
// 5. 挂载按「场景、对象、世界书」去重，现有的优先；挂载不再分位置，备份里老的按位置存的挂载一律按不分位置处理，同一本书重复的自动去掉。
//    备份里的世界书编号要先换成现有的新编号（worldbookIdMap，来自 BackupWorldbookMerger）；
//    换不到的（备份里没有这本书）、指向现在已经不存在的角色或人设的挂载，都不加进来。
internal object BackupPresetMerger {

    // 每个场景现在的官方条目编号；没有官方预设的场景记 null
    private val officialCodes = HashMap<String, Set<String>?>()

    fun merge(db: SupportSQLiteDatabase, worldbookIdMap: Map<Long, Long>) {
        db.query("SELECT * FROM backup.preset_profiles ORDER BY id").use { c ->
            while (c.moveToNext()) {
                val backupId = c.long("id")
                val scene = c.str("scene")
                val mainId = db.query(
                    "SELECT id FROM preset_profiles WHERE scene = ? AND name = ? AND official = ? LIMIT 1",
                    arrayOf<Any>(scene, c.str("name"), c.int("official")),
                ).use { if (it.moveToFirst()) it.getLong(0) else null }
                if (mainId == null) addProfile(db, c, backupId) else mergeItems(db, backupId, mainId, scene)
            }
        }
        mergeMounts(db, worldbookIdMap)
    }

    private fun mergeMounts(db: SupportSQLiteDatabase, worldbookIdMap: Map<Long, Long>) {
        db.query(
            "SELECT scene, ownerType, ownerId, worldbookId, enabled, sortNo FROM backup.worldbook_mounts ORDER BY sortNo, id",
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
                        WorldbookSceneRules.MOUNT_SLOT,
                        worldbookId,
                        c.int("enabled"),
                        c.int("sortNo"),
                    ),
                )
            }
        }
    }

    private fun addProfile(db: SupportSQLiteDatabase, c: Cursor, backupId: Long) {
        val scene = c.str("scene")
        val values = c.toValues(skip = setOf("id"))
        val inUseElsewhere = db.exists("SELECT COUNT(*) FROM preset_profiles WHERE scene = ? AND inUse = 1", scene)
        if (inUseElsewhere) values.put("inUse", 0)
        val newId = db.insertOrThrow("preset_profiles", values)
        db.query(
            "SELECT * FROM backup.preset_items WHERE presetId = ? ORDER BY sortOrder, id",
            arrayOf<Any>(backupId),
        ).use { items ->
            while (items.moveToNext()) {
                if (isRetiredOfficial(scene, items)) continue
                copyItem(db, items, newId)
            }
        }
    }

    private fun mergeItems(db: SupportSQLiteDatabase, backupId: Long, mainId: Long, scene: String) {
        db.query(
            "SELECT * FROM backup.preset_items WHERE presetId = ? ORDER BY sortOrder, id",
            arrayOf<Any>(backupId),
        ).use { items ->
            while (items.moveToNext()) {
                if (isRetiredOfficial(scene, items)) continue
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
                if (backupEdited && !mainEdited) adoptBody(db, current.first, backupBody)
            }
        }
    }

    // 备份里的一个官方条目（不能删、编号不是 custom_ 开头），编号不在这个场景现在的官方清单里，就是已经退役的条目。
    // 这个场景没有官方预设时，一律不算退役
    private fun isRetiredOfficial(scene: String, item: Cursor): Boolean {
        if (item.int("deletable") != 0) return false
        val code = item.str("stableCode")
        if (code.startsWith("custom_")) return false
        if (!officialCodes.containsKey(scene)) {
            officialCodes[scene] = builtinOfficialSeed(scene)?.items?.map { it.item.stableCode }?.toSet()
        }
        val codes = officialCodes[scene] ?: return false
        return code !in codes
    }

    // 采用备份的正文，条目版本加一
    private fun adoptBody(db: SupportSQLiteDatabase, itemId: Long, newBody: String) {
        db.execSQL(
            "UPDATE preset_items SET body = ?, version = version + 1 WHERE id = ?",
            arrayOf<Any>(newBody, itemId),
        )
    }

    private fun copyItem(db: SupportSQLiteDatabase, c: Cursor, newPresetId: Long) {
        val values = c.toValues(skip = setOf("id"))
        values.put("presetId", newPresetId)
        db.insertOrThrow("preset_items", values)
    }
}
