package com.island.phone.ai.memory.edit

import androidx.room.withTransaction
import com.island.phone.ai.memory.embed.EmbeddingTasks
import com.island.phone.ai.memory.merge.MemoryFingerprint
import com.island.phone.ai.memory.merge.MemoryListCodec
import com.island.phone.ai.memory.write.MemorySnapshot
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.memory.MemoryLinkEntity
import com.island.phone.data.db.memory.MemoryLinkType
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemoryVersionEntity
import com.island.phone.data.db.memory.MemoryVersionReason
import kotlinx.coroutines.CancellationException
import java.time.ZoneId

// 用户在屿年里改记忆、删记忆、撤销、合并、拆分、重建向量（P8-2）。只管存取，不碰界面。
// 改之前先把旧样子存进 memory_versions；正文变了就把旧向量标过期、放一个新的向量任务。
// wakeEmbedding 用来叫醒后台向量化（界面那边传 embeddingScheduler.kick）
class MemoryEditor(
    private val db: IslandDatabase,
    private val wakeEmbedding: () -> Unit,
) {
    // 想改的东西：没填的就不动。timeStart 和 timePrecision 要一起给
    class Change(
        val content: String? = null,
        val importance: Int? = null,
        val status: Int? = null,
        val memoryType: Int? = null,
        val timeStart: Long? = null,
        val timePrecision: Int? = null,
        val peopleIds: List<String>? = null,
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

    // 可以拿来合并的记忆：只列同一个角色（或群聊）名下、没删除的，最近的在前，不含自己
    suspend fun mergeChoices(id: Long, limit: Int): List<MemoryRecordEntity> = try {
        val dao = db.memoryDao()
        val me = dao.recordById(id)
        if (me == null) {
            emptyList()
        } else {
            listOf(MemoryStatus.ACTIVE, MemoryStatus.PENDING, MemoryStatus.DISPUTED)
                .flatMap { dao.listByOwner(me.ownerScope, me.ownerId, it, limit, 0) }
                .filter { it.id != id }
                .sortedByDescending { it.recordedAt }
                .take(limit)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    // 合并之后正文会是什么样，给确认弹窗看；两条不是同一个角色的返回空
    suspend fun mergePreview(keepId: Long, dropId: Long): String? = try {
        val dao = db.memoryDao()
        val keep = dao.recordById(keepId)
        val drop = dao.recordById(dropId)
        if (keep == null || drop == null || !mergeable(keep, drop)) null else mergedText(keep.content, drop.content)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    // 把 dropId 合进 keepId：两条变一条，来源和关联都留给保留的那条；合并前保留那条的旧样子先存起来
    suspend fun merge(keepId: Long, dropId: Long): Boolean = try {
        doMerge(keepId, dropId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    // 把一条拆成两条：前半留在原来这条，后半新建一条，来源复制过去，两条之间连一条「同一事件」
    suspend fun split(id: Long, first: String, second: String): Boolean = try {
        doSplit(id, first, second)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    // 单条重建向量：旧向量标过期，放一个新的向量任务
    suspend fun rebuildVector(id: Long): Boolean = try {
        val record = db.memoryDao().recordById(id)
        if (record == null || record.status == MemoryStatus.DELETED) {
            false
        } else {
            refreshVector(id, System.currentTimeMillis())
            true
        }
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
        var base = old.copy(
            content = text,
            importance = change.importance ?: old.importance,
            status = change.status ?: old.status,
            memoryType = change.memoryType ?: old.memoryType,
            peopleIds = change.peopleIds?.let { MemoryListCodec.encode(it) } ?: old.peopleIds,
        )
        val start = change.timeStart
        val precision = change.timePrecision
        if (start != null && precision != null) {
            base = base.copy(
                eventTimeStart = start,
                eventTimeEnd = null,
                timePrecision = precision,
                timezone = ZoneId.systemDefault().id,
                timeBasis = TIME_BASIS_USER,
                rawTimeText = null,
            )
        }
        if (base == old) return true
        val now = System.currentTimeMillis()
        val updated = base.copy(
            summary = if (textChanged) summaryOf(text) else old.summary,
            contentHash = if (textChanged) MemoryFingerprint.hash(text) else old.contentHash,
            editedByUser = true,
            version = old.version + 1,
            updatedAt = now,
        )
        dao.updateRecordWithIndex(updated, MemorySnapshot.toJson(old), MemoryVersionReason.EDIT, now)
        if (textChanged) refreshVector(id, now)
        return true
    }

    private suspend fun doMerge(keepId: Long, dropId: Long): Boolean {
        val dao = db.memoryDao()
        val keep = dao.recordById(keepId) ?: return false
        val drop = dao.recordById(dropId) ?: return false
        if (!mergeable(keep, drop)) return false
        val now = System.currentTimeMillis()
        val merged = mergedRecord(keep, drop, now)
        val movedSources = dao.sourcesOf(dropId).map { it.copy(id = 0, memoryId = keepId) }
        val movedLinks = dao.linksOf(dropId).mapNotNull { link ->
            val from = if (link.fromId == dropId) keepId else link.fromId
            val to = if (link.toId == dropId) keepId else link.toId
            if (from == to) null else MemoryLinkEntity(fromId = from, toId = to, linkType = link.linkType)
        }
        db.withTransaction {
            dao.updateRecordWithIndex(merged, MemorySnapshot.toJson(keep), MemoryVersionReason.MERGE, now)
            if (movedSources.isNotEmpty()) dao.insertSources(movedSources)
            if (movedLinks.isNotEmpty()) dao.insertLinks(movedLinks)
            dao.deleteMemory(dropId)
        }
        if (merged.content != keep.content) refreshVector(keepId, now)
        return dao.recordById(dropId) == null
    }

    private suspend fun doSplit(id: Long, firstRaw: String, secondRaw: String): Boolean {
        val dao = db.memoryDao()
        val old = dao.recordById(id) ?: return false
        if (old.status == MemoryStatus.DELETED) return false
        val a = firstRaw.trim()
        val b = secondRaw.trim()
        if (a.isEmpty() || b.isEmpty()) return false
        val now = System.currentTimeMillis()
        val first = old.copy(
            content = a,
            summary = summaryOf(a),
            contentHash = MemoryFingerprint.hash(a),
            editedByUser = true,
            version = old.version + 1,
            updatedAt = now,
        )
        val second = old.copy(
            id = 0,
            content = b,
            summary = summaryOf(b),
            contentHash = MemoryFingerprint.hash(b),
            editedByUser = true,
            version = 1,
            updatedAt = now,
            embeddingModelId = null,
            embeddingVersion = 0,
            supersedesId = null,
            relatedMemoryIds = "[]",
        )
        val sources = dao.sourcesOf(id)
        val newId = db.withTransaction {
            dao.updateRecordWithIndex(first, MemorySnapshot.toJson(old), MemoryVersionReason.SPLIT, now)
            val created = dao.insertRecordWithIndex(second)
            val copies = sources.map { it.copy(id = 0, memoryId = created) }
            if (copies.isNotEmpty()) dao.insertSources(copies)
            dao.insertLinks(listOf(MemoryLinkEntity(fromId = id, toId = created, linkType = MemoryLinkType.SAME_EVENT)))
            created
        }
        refreshVector(id, now)
        EmbeddingTasks.enqueue(db.memoryAuxDao(), newId, now)
        wakeEmbedding()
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

    // 最近一次存下的旧版本，如果是用户的编辑，并且和现在不一样，就能撤销。
    // 后台自动改的（被新状态取代、标成有争议）不在这里撤销；合并、拆分会动到另一条记忆，只还原一条会不完整，所以也不提供撤销。
    // 恢复之后现在就和旧版本一样了，所以不会再显示撤销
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

    private fun mergeable(keep: MemoryRecordEntity, drop: MemoryRecordEntity): Boolean =
        keep.id != drop.id &&
            keep.ownerScope == drop.ownerScope &&
            keep.ownerId == drop.ownerId &&
            keep.status != MemoryStatus.DELETED &&
            drop.status != MemoryStatus.DELETED

    // 合并后的正文：一条已经包含另一条就用长的那条，否则两条上下接起来
    private fun mergedText(a: String, b: String): String = when {
        a.contains(b) -> a
        b.contains(a) -> b
        else -> a.trimEnd() + "\n" + b.trim()
    }

    private fun union(a: String, b: String): String =
        MemoryListCodec.encode((MemoryListCodec.decode(a) + MemoryListCodec.decode(b)).distinct())

    private fun mergedRecord(keep: MemoryRecordEntity, drop: MemoryRecordEntity, now: Long): MemoryRecordEntity {
        val text = mergedText(keep.content, drop.content)
        val textChanged = text != keep.content
        val useDropTime = keep.eventTimeStart == null && drop.eventTimeStart != null
        val base = keep.copy(
            content = text,
            summary = if (textChanged) summaryOf(text) else keep.summary,
            contentHash = if (textChanged) MemoryFingerprint.hash(text) else keep.contentHash,
            peopleIds = union(keep.peopleIds, drop.peopleIds),
            placeIds = union(keep.placeIds, drop.placeIds),
            topicTags = union(keep.topicTags, drop.topicTags),
            importance = maxOf(keep.importance, drop.importance),
            confidence = maxOf(keep.confidence, drop.confidence),
            feeling = keep.feeling ?: drop.feeling,
            uncertainty = keep.uncertainty ?: drop.uncertainty,
            editedByUser = true,
            version = keep.version + 1,
            updatedAt = now,
        )
        return if (useDropTime) {
            base.copy(
                eventTimeStart = drop.eventTimeStart,
                eventTimeEnd = drop.eventTimeEnd,
                timePrecision = drop.timePrecision,
                timezone = drop.timezone,
                timeBasis = drop.timeBasis,
                rawTimeText = drop.rawTimeText,
            )
        } else {
            base
        }
    }

    // 一句话摘要：取正文第一句，超过 40 个字截断（和写入那一步的写法一致）
    private fun summaryOf(text: String): String {
        val end = text.indexOfFirst { it == '。' || it == '！' || it == '？' || it == '!' || it == '?' || it == '\n' }
        val first = (if (end >= 0) text.substring(0, end + 1) else text).trim()
        return if (first.length > SUMMARY_MAX) first.substring(0, SUMMARY_MAX) else first
    }

    private companion object {
        const val SUMMARY_MAX = 40
        const val TIME_BASIS_USER = "user"
        val UNDOABLE = setOf(MemoryVersionReason.EDIT)
    }
}
