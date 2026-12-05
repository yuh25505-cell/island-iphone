package com.island.phone.data.preset

import androidx.room.withTransaction
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.PresetItemSource
import com.island.phone.data.db.preset.PresetItemVersionEntity

// 条目的历史正文：每个条目最多留最近 5 个旧正文（上限在 PresetLimits.KEEP_VERSIONS，保存时由 PresetDao 自动裁剪）。
// 两种用法：
// 1. 撤销（undo）：回到上一个正文，并把用掉的那条历史删掉，连续撤销能一步一步往回退
// 2. 恢复某一个（restore）：从历史列表里点一个，当前正文先存进历史，再换成点中的那个，点中的那条历史还留着
// 世界书位置条目没有正文可改，两种都不处理
class PresetHistory(
    private val db: IslandDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val dao get() = db.presetDao()

    // 最近的在最前面
    suspend fun list(itemId: Long): List<PresetItemVersionEntity> = dao.versionsOf(itemId)

    suspend fun restore(itemId: Long, versionId: Long): Boolean = db.withTransaction {
        val item = dao.itemById(itemId) ?: return@withTransaction false
        if (item.contentSource == PresetItemSource.WORLDBOOK_SLOT) return@withTransaction false
        val target = dao.versionsOf(itemId).firstOrNull { it.id == versionId } ?: return@withTransaction false
        if (target.body != item.body) {
            val now = clock()
            dao.updateItemWithHistory(item.copy(body = target.body, version = item.version + 1), item.body, now)
            touchPreset(db, item.presetId, now)
        }
        true
    }

    suspend fun undo(itemId: Long): Boolean = db.withTransaction {
        val item = dao.itemById(itemId) ?: return@withTransaction false
        if (item.contentSource == PresetItemSource.WORLDBOOK_SLOT) return@withTransaction false
        val latest = dao.versionsOf(itemId).firstOrNull() ?: return@withTransaction false
        dao.deleteVersion(latest.id)
        dao.updateItem(item.copy(body = latest.body, version = maxOf(1, item.version - 1)))
        touchPreset(db, item.presetId, clock())
        true
    }
}
