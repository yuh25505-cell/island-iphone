package com.island.phone.ai.memory.edit

import com.island.phone.ai.memory.embed.EmbeddingTasks
import com.island.phone.ai.memory.merge.MemoryFingerprint
import com.island.phone.ai.memory.write.MemorySnapshot
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemoryVersionEntity
import com.island.phone.data.db.memory.MemoryVersionReason
import kotlinx.coroutines.CancellationException

// 用户在屿年里改记忆、删记忆、撤销（P8-2）。只管存取，不碰界面。
// 改之前先把旧样子存进 memory_versions；正文变了就把旧向量标过期、放一个新的向量任务。
// wakeEmbedding 用来叫醒后台向量化（界面那边传 embeddingScheduler.kick）
class MemoryEditor(
    private val db: IslandDatabase,
    private val wakeEmbedding: () -> Unit,
) {
    // 想改的东西：没填的就不动
    class Change(
        val content: String? = null,
        val importance: Int? = null,
        val status: Int? = null,
        val memoryType: Int? = null,
    )

    suspend fun edit(id: Long, change: Change): Boolean = try {
        doEdit(id, change)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    // 删除：正文、向量、来源、关联、检索索引、旧版本、召回回执一起删。删完再查一次，还在就如实说没成功
    suspend fun delete(id: Long): Boolean = try {
        db.memoryDao().deleteMemory(id)
        db.memoryDao().recordById(id) == null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    // 最近一次改动能不能撤销
    suspend fun undoable(id: Long): Boolean = try {
        latestUndoable(id) != null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    suspend fun undo(id: Long): Boolean = try {
        doUndo(id)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    private suspend fun doEdit(id: Long, change: Change): Boolean {
        val dao = db.memoryDao()
        val old = dao.recordById(id) ?: return false
        if (old.status == MemoryStatus.DELETED) return false
        val text = change.content?.trim() ?: old.content
        if (text.isEmpty()) return false
        val textChanged = text != old.content
        val importance = change.importance ?: old.importance
        val status = change.status ?: old.status
        val type = change.memoryType ?: old.memoryType
        if (!textChanged && importance == old.importance && status == old.status && type == old.memoryType) {
            return true
        }
        val now = System.currentTimeMillis()
        val updated = old.copy(
            content = text,
            summary = if (textChanged) summaryOf(text) else old.summary,
            contentHash = if (textChanged) MemoryFingerprint.hash(text) else old.contentHash,
            importance = importance,
            status = status,
            memoryType = type,
            editedByUser = true,
            version = old.version + 1,
            updatedAt = now,
        )
        dao.updateRecordWithIndex(updated, MemorySnapshot.toJson(old), MemoryVersionReason.EDIT, now)
        if (textChanged) refreshVector(id, now)
        return true
    }

    private suspend fun doUndo(id: Long): Boolean {
        val dao = db.memoryDao()
        val current = dao.recordById(id) ?: return false
        val found = latestUndoable(id) ?: return false
        val now = System.currentTimeMillis()
        // 恢复时不再另存一份旧版本，免得撤销本身又多出一条要撤销的记录
        dao.updateRecordWithIndex(found.second.copy(updatedAt = now), null, MemoryVersionReason.EDIT, now)
        if (found.second.content != current.content) refreshVector(id, now)
        return true
    }

    // 最近一次存下的旧版本，如果是用户的编辑、合并、拆分，并且和现在不一样，就能撤销。
    // 后台自动改的（被新状态取代、标成有争议）不在这里撤销。恢复之后现在就和旧版本一样了，所以不会再显示撤销
    private suspend fun latestUndoable(id: Long): Pair<MemoryVersionEntity, MemoryRecordEntity>? {
        val dao = db.memoryDao()
        val current = dao.recordById(id) ?: return null
        val latest = dao.versionsOf(id).firstOrNull() ?: return null
        if (latest.reason !in UNDOABLE) return null
        val restored = MemorySnapshotReader.fromJson(latest.snapshotJson) ?: return null
        if (restored.id != id) return null
        if (restored.copy(updatedAt = 0L) == current.copy(updatedAt = 0L)) return null
        return latest to restored
    }

    private suspend fun refreshVector(id: Long, now: Long) {
        db.memoryDao().markEmbeddingsStale(id)
        EmbeddingTasks.enqueue(db.memoryAuxDao(), id, now)
        wakeEmbedding()
    }

    // 一句话摘要：取正文第一句，超过 40 个字截断（和写入那一步的写法一致）
    private fun summaryOf(text: String): String {
        val end = text.indexOfFirst { it == '。' || it == '！' || it == '？' || it == '!' || it == '?' || it == '\n' }
        val first = (if (end >= 0) text.substring(0, end + 1) else text).trim()
        return if (first.length > SUMMARY_MAX) first.substring(0, SUMMARY_MAX) else first
    }

    private companion object {
        const val SUMMARY_MAX = 40
        val UNDOABLE = setOf(MemoryVersionReason.EDIT, MemoryVersionReason.MERGE, MemoryVersionReason.SPLIT)
    }
}
