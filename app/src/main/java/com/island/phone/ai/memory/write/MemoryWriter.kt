package com.island.phone.ai.memory.write

import com.island.phone.ai.memory.input.MemoryInput
import com.island.phone.ai.memory.merge.DedupDecision
import com.island.phone.ai.memory.merge.MemoryDeduper
import com.island.phone.ai.memory.merge.MemoryFingerprint
import com.island.phone.ai.memory.merge.MemoryListCodec
import com.island.phone.ai.memory.summarize.MemoryTaskPayload
import com.island.phone.ai.memory.validate.MemoryValidator
import com.island.phone.ai.memory.validate.ValidatedMemory
import com.island.phone.ai.parse.MemoryCandidate
import com.island.phone.data.db.memory.MemoryLinkEntity
import com.island.phone.data.db.memory.MemoryLinkType
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemorySourceEntity
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemoryTaskEntity
import com.island.phone.data.db.memory.MemoryVersionReason
import com.island.phone.data.db.memory.MemoryVisibility
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException

// 一次写入的回执：新增几条、合并几条、更新几条、待确认几条、失败几条
class MemoryWriteReceipt(
    val taskId: Long?,
    // 全新记下来的（包括「更早的一段历史」）
    val added: Int,
    // 同一件事的补充，合并进了原来的记忆
    val merged: Int,
    // 原来已经有了，只多加了一条来源
    val duplicate: Int,
    // 同一个事实出现了新状态：新的取代旧的（旧的保留，标已被更新）
    val updated: Int,
    // 新旧说法对不上、解释不了，两条都标了「有争议」
    val disputed: Int,
    // 新增的里面有几条是「待确认」
    val pending: Int,
    val failed: Int,
    // 有几条记忆放进了向量化队列
    val embedQueued: Int,
    // 失败时的原因；成功是空
    val error: String?,
) {
    val ok: Boolean get() = error == null
}

// 落库事务（P6-6）：校验 → 去重合并 → 写记忆、来源、关联 → 放进向量化队列 → 推进水位 → 候选任务标完成，
// 全部在同一个事务里。任何一步出错整体回滚：记忆表一条都不多、水位不动、候选任务还在，聊天原文本来就不在这里，不会丢。
class MemoryWriter(
    private val store: MemoryWriteStore,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val zone: ZoneId = ZoneId.systemDefault(),
    // 事务成功提交、并且有记忆放进了向量化队列时叫一声（用来叫醒后台向量化）
    private val onEmbedQueued: () -> Unit = {},
) {

    // 任务队列里的一条候选任务
    suspend fun writeTask(task: MemoryTaskEntity): MemoryWriteReceipt {
        val parsed = MemoryTaskPayload.readCandidates(task.payload)
        if (parsed == null) {
            val why = "任务内容看不懂"
            runCatching { store.failTask(task.id, why, clock(), giveUp = true) }
            return failedReceipt(task.id, 0, why)
        }
        return writeCandidates(task.id, parsed.first, parsed.second)
    }

    // 把队列里所有等着写入的候选任务各写一遍；一条失败不影响别的
    suspend fun writeAllWaiting(): List<MemoryWriteReceipt> = store.waitingTasks().map { writeTask(it) }

    suspend fun writeCandidates(
        taskId: Long?,
        input: MemoryInput,
        candidates: List<MemoryCandidate>,
    ): MemoryWriteReceipt {
        val now = clock()
        return try {
            val validated = MemoryValidator.validate(candidates, input, zone)
            val receipt = store.atomic { Run(input, now).execute(taskId, validated) }
            if (receipt.embedQueued > 0) onEmbedQueued()
            receipt
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val why = e.message ?: "写入失败"
            if (taskId != null) runCatching { store.failTask(taskId, why, now, giveUp = false) }
            failedReceipt(taskId, candidates.size, why)
        }
    }

    private fun failedReceipt(taskId: Long?, count: Int, why: String) =
        MemoryWriteReceipt(taskId, 0, 0, 0, 0, 0, 0, maxOf(count, 1), 0, why)

    // 一次写入里要记的数，每次写入各用一份
    private inner class Run(val input: MemoryInput, val now: Long) {
        var added = 0
        var merged = 0
        var duplicate = 0
        var updated = 0
        var disputed = 0
        var pending = 0
        var queued = 0
        val sourced = HashSet<Long>()
        var pool: MutableList<MemoryRecordEntity> = ArrayList()

        suspend fun execute(taskId: Long?, items: List<ValidatedMemory>): MemoryWriteReceipt {
            pool = store.liveRecords(input.ownerScope, input.ownerId).toMutableList()
            for (m in items) apply(m)
            // 手动提交的一段文字没有原文编号，不推进水位
            if (input.manualText == null) {
                store.advanceWatermark(input.sourceKey, input.toRecordId, input.endTime, now)
            }
            if (taskId != null) store.finishTask(taskId, now)
            return MemoryWriteReceipt(taskId, added, merged, duplicate, updated, disputed, pending, 0, queued, null)
        }

        private suspend fun apply(m: ValidatedMemory) {
            when (val d = MemoryDeduper.decide(m, input.ownerScope, input.ownerId, pool, zone)) {
                DedupDecision.Add -> {
                    insertNew(m, m.status)
                    added++
                }
                is DedupDecision.Duplicate -> {
                    addSource(d.existingId)
                    duplicate++
                }
                is DedupDecision.Merge -> mergeInto(m, d)
                is DedupDecision.Supersede -> supersede(m, d)
                is DedupDecision.Historical -> {
                    insertNew(m, m.status, validTo = d.validTo)
                    added++
                }
                is DedupDecision.Dispute -> dispute(m, d)
            }
        }

        private suspend fun insertNew(
            m: ValidatedMemory,
            status: Int,
            supersedes: Long? = null,
            validFrom: Long? = null,
            validTo: Long? = null,
        ): Long {
            val record = MemoryRecordEntity(
                ownerScope = input.ownerScope,
                ownerId = input.ownerId,
                visibility = MemoryVisibility.PRIVATE,
                sourceApp = input.sourceApp,
                sourceType = input.scene,
                eventTimeStart = m.eventStart,
                eventTimeEnd = m.eventEnd,
                recordedAt = now,
                updatedAt = now,
                timePrecision = m.timePrecision,
                timezone = zone.id,
                content = m.content,
                summary = "",
                peopleIds = MemoryListCodec.encode(m.peopleTokens()),
                topicTags = MemoryListCodec.encode(cleanTopics(m.topics)),
                importance = m.importance,
                confidence = m.confidence,
                memoryType = m.memoryType,
                status = status,
                validFrom = validFrom,
                validTo = validTo,
                contentHash = MemoryFingerprint.hash(m.content),
                supersedesId = supersedes,
                feeling = m.feeling,
                timeBasis = m.timeBasis,
                rawTimeText = m.rawTimeText,
                needsCalendarLink = m.needsCalendarLink,
                commitmentData = m.commitment?.let {
                    MemoryListCodec.encode(listOf(it.description, it.dueAt.orEmpty()))
                },
            )
            val id = store.insertRecord(record)
            pool.add(record.copy(id = id))
            if (status == MemoryStatus.PENDING) pending++
            addSource(id)
            queueEmbedding(id)
            return id
        }

        private suspend fun mergeInto(m: ValidatedMemory, d: DedupDecision.Merge) {
            val old = pool.firstOrNull { it.id == d.existingId }
            if (old == null) {
                insertNew(m, m.status)
                added++
                return
            }
            val plan = d.plan
            val content = plan.content ?: old.content
            val contentChanged = content != old.content
            val people = MemoryListCodec.encode(plan.people)
            val topics = MemoryListCodec.encode(plan.topics)
            val changed = contentChanged || people != old.peopleIds || topics != old.topicTags ||
                plan.importance != old.importance || plan.confidence != old.confidence
            if (changed) {
                val next = old.copy(
                    content = content,
                    contentHash = if (contentChanged) MemoryFingerprint.hash(content) else old.contentHash,
                    peopleIds = people,
                    topicTags = topics,
                    importance = plan.importance,
                    confidence = plan.confidence,
                    updatedAt = now,
                    version = old.version + 1,
                )
                store.updateRecord(next, old, MemoryVersionReason.MERGE, now)
                replace(next)
                if (contentChanged) {
                    store.markEmbeddingStale(old.id)
                    queueEmbedding(old.id)
                }
                merged++
            } else {
                duplicate++
            }
            addSource(old.id)
        }

        // 新记忆取代旧的：新的带「取代」关系和有效期起点，旧的标已被更新、有效期截止，旧的保留不删
        private suspend fun supersede(m: ValidatedMemory, d: DedupDecision.Supersede) {
            val old = pool.firstOrNull { it.id == d.oldId }
            if (old == null) {
                insertNew(m, m.status)
                added++
                return
            }
            val newId = insertNew(m, m.status, supersedes = old.id, validFrom = d.changeAt)
            val closed = old.copy(
                status = MemoryStatus.SUPERSEDED,
                validTo = d.changeAt,
                updatedAt = now,
                version = old.version + 1,
            )
            store.updateRecord(closed, old, MemoryVersionReason.SUPERSEDE, now)
            pool.removeAll { it.id == old.id }
            store.addLink(MemoryLinkEntity(fromId = newId, toId = old.id, linkType = MemoryLinkType.FOLLOW_UP))
            updated++
        }

        // 新旧说法对不上：新增一条，新旧两条都标有争议，等用户确认
        private suspend fun dispute(m: ValidatedMemory, d: DedupDecision.Dispute) {
            val newId = insertNew(m, MemoryStatus.DISPUTED)
            val old = pool.firstOrNull { it.id == d.existingId }
            if (old != null) {
                if (old.status != MemoryStatus.DISPUTED) {
                    val marked = old.copy(status = MemoryStatus.DISPUTED, updatedAt = now, version = old.version + 1)
                    store.updateRecord(marked, old, MemoryVersionReason.DISPUTE, now)
                    replace(marked)
                }
                store.addLink(MemoryLinkEntity(fromId = newId, toId = old.id, linkType = MemoryLinkType.SAME_EVENT))
            }
            disputed++
        }

        private fun replace(record: MemoryRecordEntity) {
            val index = pool.indexOfFirst { it.id == record.id }
            if (index >= 0) pool[index] = record
        }

        // 同一条记忆在同一次写入里只记一条来源
        private suspend fun addSource(memoryId: Long) {
            if (!sourced.add(memoryId)) return
            store.addSource(
                MemorySourceEntity(
                    memoryId = memoryId,
                    sourceApp = input.sourceApp,
                    sourceRecordId = "${input.sourceKey}#${input.fromRecordId}-${input.toRecordId}",
                ),
            )
        }

        private suspend fun queueEmbedding(memoryId: Long) {
            store.queueEmbedding(memoryId, now)
            queued++
        }

        private fun cleanTopics(list: List<String>): List<String> =
            list.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }
}
