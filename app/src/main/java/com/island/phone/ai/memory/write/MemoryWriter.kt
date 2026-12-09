package com.island.phone.ai.memory.write

import androidx.room.withTransaction
import com.island.phone.ai.memory.embed.EmbeddingTasks
import com.island.phone.ai.memory.input.MemoryInput
import com.island.phone.ai.memory.input.MemoryWatermarkStore
import com.island.phone.ai.memory.merge.DedupDecision
import com.island.phone.ai.memory.merge.MemoryDeduper
import com.island.phone.ai.memory.merge.MemoryFingerprint
import com.island.phone.ai.memory.merge.MemoryListCodec
import com.island.phone.ai.memory.merge.MergePlan
import com.island.phone.ai.memory.summarize.MemoryTaskPayload
import com.island.phone.ai.memory.validate.MemoryValidator
import com.island.phone.ai.memory.validate.ValidatedMemory
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.memory.MemoryLinkEntity
import com.island.phone.data.db.memory.MemoryLinkType
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemorySourceEntity
import com.island.phone.data.db.memory.MemorySourceRole
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemoryTaskEntity
import com.island.phone.data.db.memory.MemoryTaskStatus
import com.island.phone.data.db.memory.MemoryTaskType
import com.island.phone.data.db.memory.MemoryVersionReason
import com.island.phone.data.db.memory.MemoryVisibility
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId

// 一次写入的结果
sealed interface WriteOutcome {
    // 全部写成了，回执已留在任务里
    class Written(val taskId: Long, val receipt: MemoryReceipt) : WriteOutcome

    // 这个任务不是等着写入的候选（找不到、已写完、或是别的种类的任务），什么都没动
    class NotApplicable(val message: String) : WriteOutcome

    // 没写成。整批已撤回，记忆表、来源、关联、向量任务、水位都和写之前一模一样；任务标「失败」，原因留在任务里，可以手动再写一次
    class Failed(val taskId: Long, val message: String, val receipt: MemoryReceipt) : WriteOutcome
}

// 落库（P6-6）：把任务队列里校验通过的候选，在同一个事务里做完：
// 校验 → 去重合并 → 写记忆、来源、关联 → 放向量任务 → 推进水位 → 任务换成回执。
// 任何一步出错整体撤回，不留半条；聊天原文不碰，水位不前进。
// 用户改过的记忆，后台合并时正文、重要性、可信度、感受都不动；每次改动前的旧样子存进 memory_versions。
class MemoryWriter(
    private val db: IslandDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    // 事务成功提交之后叫一下：用来叫醒后台向量化
    private val afterCommit: () -> Unit = {},
    // 所有写入都做完、提交之前叫一下（还在事务里）：测试用来模拟「最后一步失败」
    private val beforeCommit: suspend () -> Unit = {},
) {
    private val mutex = Mutex()
    private val dao get() = db.memoryDao()
    private val aux get() = db.memoryAuxDao()

    // 写一条候选任务。状态是等待或失败的都可以写（失败的就是手动重试）
    suspend fun write(taskId: Long): WriteOutcome = mutex.withLock { writeLocked(taskId) }

    // 把队列里所有等着写的候选任务依次写完，别的种类的任务不碰
    suspend fun writeAllPending(): List<WriteOutcome> = mutex.withLock {
        aux.dueTasksOfType(MemoryTaskType.SUMMARIZE, MemoryTaskStatus.PENDING, clock(), PENDING_BATCH)
            .filter { MemoryTaskPayload.stageOf(it.payload) == MemoryTaskPayload.STAGE_CANDIDATES }
            .map { writeLocked(it.id) }
    }

    private suspend fun writeLocked(taskId: Long): WriteOutcome {
        val task = aux.taskById(taskId) ?: return WriteOutcome.NotApplicable("找不到这个任务")
        if (task.taskType != MemoryTaskType.SUMMARIZE ||
            MemoryTaskPayload.stageOf(task.payload) != MemoryTaskPayload.STAGE_CANDIDATES
        ) {
            return WriteOutcome.NotApplicable("这个任务不是等着写入的候选")
        }
        val parsed = MemoryTaskPayload.readCandidates(task.payload)
            ?: return failed(task, "任务里的候选读不出来", 0)
        val input = parsed.first
        val now = clock()
        val zoneId = zone()
        val memories = MemoryValidator.validate(parsed.second, input, zoneId)
        return try {
            val receipt = db.withTransaction { applyAll(task, input, memories, now, zoneId) }
            runCatching { afterCommit() }
            WriteOutcome.Written(task.id, receipt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(task, "写入没有完成，已整体撤回：" + (e.message ?: e.javaClass.simpleName), memories.size)
        }
    }

    private suspend fun failed(task: MemoryTaskEntity, message: String, count: Int): WriteOutcome {
        try {
            aux.updateTask(
                task.copy(
                    status = MemoryTaskStatus.FAILED,
                    retryCount = task.retryCount + 1,
                    errorReason = message,
                    updatedAt = clock(),
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 连记失败原因都没记成：任务还是原样留在队列里，下次还能再写
        }
        return WriteOutcome.Failed(task.id, message, MemoryReceipt(0, 0, 0, 0, 0, count))
    }

    private class Counts {
        var added = 0
        var merged = 0
        var updated = 0
        var pending = 0
        var disputed = 0
    }

    private suspend fun applyAll(
        task: MemoryTaskEntity,
        input: MemoryInput,
        memories: List<ValidatedMemory>,
        now: Long,
        zoneId: ZoneId,
    ): MemoryReceipt {
        val counts = Counts()
        // 对照的范围只有这个归属对象自己名下的记忆；写的过程中新进来的也加进去，同一批里重复的也能认出来
        val pool = ArrayList(dao.recordsOfOwnerByStatus(input.ownerScope, input.ownerId, LIVE_STATUSES))
        val ref = sourceRef(input, now)
        for (m in memories) {
            if (m.content.isBlank()) continue
            val decision = MemoryDeduper.decide(m, input.ownerScope, input.ownerId, pool, zoneId)
            apply(decision, m, input, ref, now, zoneId, pool, counts)
        }
        // 手动提交的文字没有「第几条消息」，不推进水位
        if (input.manualText == null) {
            MemoryWatermarkStore(aux).advance(input.sourceKey, input.toRecordId, input.endTime, now)
        }
        val receipt = MemoryReceipt(counts.added, counts.merged, counts.updated, counts.pending, counts.disputed, 0)
        aux.updateTask(
            task.copy(
                payload = receipt.toPayload(input, now),
                status = MemoryTaskStatus.DONE,
                errorReason = null,
                rawResponse = null,
                updatedAt = now,
            ),
        )
        beforeCommit()
        return receipt
    }

    private suspend fun apply(
        decision: DedupDecision,
        m: ValidatedMemory,
        input: MemoryInput,
        ref: String,
        now: Long,
        zoneId: ZoneId,
        pool: MutableList<MemoryRecordEntity>,
        counts: Counts,
    ) {
        when (decision) {
            DedupDecision.Add -> {
                insertNew(m, input, ref, now, zoneId, m.status, null, null, null, emptyList(), pool, counts)
                counts.added++
            }

            is DedupDecision.Duplicate -> {
                val old = dao.recordById(decision.existingId)
                if (old == null) {
                    insertNew(m, input, ref, now, zoneId, m.status, null, null, null, emptyList(), pool, counts)
                    counts.added++
                } else {
                    addSource(old.id, input, ref)
                    counts.merged++
                }
            }

            is DedupDecision.Merge -> {
                val old = dao.recordById(decision.existingId)
                if (old == null) {
                    insertNew(m, input, ref, now, zoneId, m.status, null, null, null, emptyList(), pool, counts)
                    counts.added++
                } else {
                    mergeInto(old, decision.plan, m, now, pool)
                    addSource(old.id, input, ref)
                    counts.merged++
                }
            }

            is DedupDecision.Supersede -> {
                val old = dao.recordById(decision.oldId)
                if (old == null) {
                    insertNew(m, input, ref, now, zoneId, m.status, null, null, null, emptyList(), pool, counts)
                } else {
                    // 新的从变化那一刻起算有效；旧的保留不删，标「已被更新」，有效期截到那一刻
                    val fresh = insertNew(
                        m, input, ref, now, zoneId, m.status, decision.changeAt, null, old.id, listOf(old.id), pool, counts,
                    )
                    val closed = old.copy(
                        status = MemoryStatus.SUPERSEDED,
                        validTo = decision.changeAt,
                        relatedMemoryIds = idsJson((parseIds(old.relatedMemoryIds) + fresh.id).distinct()),
                        updatedAt = now,
                        version = old.version + 1,
                    )
                    dao.updateRecordWithIndex(closed, MemorySnapshot.toJson(old), MemoryVersionReason.AUTO_UPDATE, now)
                    dao.insertLinks(listOf(MemoryLinkEntity(fromId = old.id, toId = fresh.id, linkType = MemoryLinkType.FOLLOW_UP)))
                    replaceInPool(pool, closed)
                    counts.updated++
                }
                counts.added++
            }

            is DedupDecision.Historical -> {
                insertNew(m, input, ref, now, zoneId, m.status, null, decision.validTo, null, emptyList(), pool, counts)
                counts.added++
            }

            is DedupDecision.Dispute -> {
                val old = dao.recordById(decision.existingId)
                if (old == null) {
                    insertNew(m, input, ref, now, zoneId, m.status, null, null, null, emptyList(), pool, counts)
                } else {
                    // 新旧都标「有争议」，等用户确认；谁也不删
                    val fresh = insertNew(
                        m, input, ref, now, zoneId, MemoryStatus.DISPUTED, null, null, null, listOf(old.id), pool, counts,
                    )
                    if (old.status != MemoryStatus.DISPUTED) {
                        val marked = old.copy(
                            status = MemoryStatus.DISPUTED,
                            relatedMemoryIds = idsJson((parseIds(old.relatedMemoryIds) + fresh.id).distinct()),
                            updatedAt = now,
                            version = old.version + 1,
                        )
                        dao.updateRecordWithIndex(marked, MemorySnapshot.toJson(old), MemoryVersionReason.AUTO_UPDATE, now)
                        replaceInPool(pool, marked)
                    }
                    dao.insertLinks(listOf(MemoryLinkEntity(fromId = old.id, toId = fresh.id, linkType = MemoryLinkType.SAME_EVENT)))
                    counts.disputed++
                }
                counts.added++
            }
        }
    }

    // 新增一条记忆：正文、全文索引、第一条来源、待向量化任务一起放好
    private suspend fun insertNew(
        m: ValidatedMemory,
        input: MemoryInput,
        ref: String,
        now: Long,
        zoneId: ZoneId,
        status: Int,
        validFrom: Long?,
        validTo: Long?,
        supersedesId: Long?,
        related: List<Long>,
        pool: MutableList<MemoryRecordEntity>,
        counts: Counts,
    ): MemoryRecordEntity {
        val content = m.content.trim()
        val draft = MemoryRecordEntity(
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
            timezone = zoneId.id,
            content = content,
            summary = summaryOf(content),
            peopleIds = MemoryListCodec.encode(m.peopleTokens()),
            topicTags = MemoryListCodec.encode(cleanTopics(m.topics)),
            importance = m.importance,
            confidence = m.confidence,
            memoryType = m.memoryType,
            status = status,
            validFrom = validFrom,
            validTo = validTo,
            contentHash = MemoryFingerprint.hash(content),
            supersedesId = supersedesId,
            relatedMemoryIds = idsJson(related),
            feeling = m.feeling?.trim()?.takeIf { it.isNotEmpty() },
            timeBasis = m.timeBasis,
            rawTimeText = m.rawTimeText,
            needsCalendarLink = m.needsCalendarLink,
            commitmentData = m.commitment?.let { MemoryListCodec.encode(listOf(it.description, it.dueAt.orEmpty())) },
            uncertainty = m.uncertainties.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("；").ifEmpty { null },
        )
        val id = dao.insertRecordWithIndex(draft)
        dao.insertSources(
            listOf(
                MemorySourceEntity(
                    memoryId = id,
                    sourceApp = input.sourceApp,
                    sourceRecordId = ref,
                    role = MemorySourceRole.ORIGINAL,
                ),
            ),
        )
        EmbeddingTasks.enqueue(aux, id, now)
        val saved = draft.copy(id = id)
        pool.add(saved)
        if (status == MemoryStatus.PENDING) counts.pending++
        return saved
    }

    // 并进已有的记忆：用户改过的记忆，正文、重要性、可信度、感受都不动，只补人物和主题；
    // 正文真的变了就把旧向量标过期、放新的向量任务；什么都没变就不动记忆，只补来源
    private suspend fun mergeInto(
        old: MemoryRecordEntity,
        plan: MergePlan,
        m: ValidatedMemory,
        now: Long,
        pool: MutableList<MemoryRecordEntity>,
    ) {
        val keepMine = old.editedByUser
        val newContent = if (keepMine) old.content else (plan.content?.trim()?.takeIf { it.isNotEmpty() } ?: old.content)
        val contentChanged = newContent != old.content
        val newFeeling = m.feeling?.trim()?.takeIf { it.isNotEmpty() }
        val merged = old.copy(
            content = newContent,
            summary = if (contentChanged) summaryOf(newContent) else old.summary,
            contentHash = if (contentChanged) MemoryFingerprint.hash(newContent) else old.contentHash,
            peopleIds = MemoryListCodec.encode(plan.people),
            topicTags = MemoryListCodec.encode(plan.topics),
            importance = if (keepMine) old.importance else plan.importance,
            confidence = if (keepMine) old.confidence else plan.confidence,
            feeling = old.feeling ?: (if (keepMine) null else newFeeling),
        )
        if (merged == old) return
        val saved = merged.copy(updatedAt = now, version = old.version + 1)
        dao.updateRecordWithIndex(saved, MemorySnapshot.toJson(old), MemoryVersionReason.MERGE, now)
        if (contentChanged) {
            dao.markEmbeddingsStale(old.id)
            EmbeddingTasks.enqueue(aux, old.id, now)
        }
        replaceInPool(pool, saved)
    }

    // 给记忆多记一条来源；同一个来源已经记过就不重复记
    private suspend fun addSource(memoryId: Long, input: MemoryInput, ref: String) {
        val known = dao.sourcesOf(memoryId).any { it.sourceApp == input.sourceApp && it.sourceRecordId == ref }
        if (known) return
        dao.insertSources(
            listOf(
                MemorySourceEntity(
                    memoryId = memoryId,
                    sourceApp = input.sourceApp,
                    sourceRecordId = ref,
                    role = MemorySourceRole.SUPPLEMENT,
                ),
            ),
        )
    }

    private fun replaceInPool(pool: MutableList<MemoryRecordEntity>, saved: MemoryRecordEntity) {
        val index = pool.indexOfFirst { it.id == saved.id }
        if (index >= 0) pool[index] = saved else pool.add(saved)
    }

    // 来源引用：哪个来源的哪一段。手动提交的没有范围，用提交时间区分
    private fun sourceRef(input: MemoryInput, now: Long): String =
        if (input.manualText != null) "manual:$now" else "${input.sourceKey}#${input.fromRecordId}-${input.toRecordId}"

    private fun cleanTopics(topics: List<String>): List<String> =
        topics.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    companion object {
        // 参与对照的记忆状态：正常、待确认、有争议；已被更新、归档、删除的不参与（和去重判断那边一致）
        val LIVE_STATUSES = listOf(MemoryStatus.ACTIVE, MemoryStatus.PENDING, MemoryStatus.DISPUTED)
        const val PENDING_BATCH = 100
        private const val MAX_SUMMARY = 40

        // 一句话摘要：正文的第一句，太长就截断加省略号
        fun summaryOf(content: String): String {
            val text = content.trim().replace(Regex("\\s+"), " ")
            val stop = text.indexOfFirst { it in "。！？!?；;" }
            val first = if (stop in 1 until MAX_SUMMARY) text.substring(0, stop + 1) else text
            return if (first.length > MAX_SUMMARY) first.take(MAX_SUMMARY) + "…" else first
        }

        // 记忆表里「关联记忆」存的是数字数组，如 [3,8]
        fun idsJson(ids: List<Long>): String = ids.joinToString(",", "[", "]")

        fun parseIds(json: String?): List<Long> =
            Regex("\\d+").findAll(json.orEmpty()).mapNotNull { it.value.toLongOrNull() }.toList()
    }
}
