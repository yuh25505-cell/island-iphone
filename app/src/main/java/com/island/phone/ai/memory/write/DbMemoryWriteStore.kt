package com.island.phone.ai.memory.write

import androidx.room.withTransaction
import com.island.phone.ai.memory.embed.EmbeddingTasks
import com.island.phone.ai.memory.input.MemoryWatermarkStore
import com.island.phone.ai.memory.summarize.MemoryTaskPayload
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.memory.MemoryLinkEntity
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemorySourceEntity
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemoryTaskEntity
import com.island.phone.data.db.memory.MemoryTaskStatus
import com.island.phone.data.db.memory.MemoryTaskType

// 写入用的真实存取：全部走数据库，atomic 就是一个数据库事务
class DbMemoryWriteStore(private val db: IslandDatabase) : MemoryWriteStore {
    private val memory get() = db.memoryDao()
    private val aux get() = db.memoryAuxDao()

    override suspend fun <T> atomic(block: suspend () -> T): T = db.withTransaction { block() }

    override suspend fun liveRecords(scope: Int, ownerId: Long): List<MemoryRecordEntity> =
        memory.recordsOfOwnerByStatus(
            scope,
            ownerId,
            listOf(MemoryStatus.ACTIVE, MemoryStatus.DISPUTED, MemoryStatus.PENDING),
        )

    override suspend fun insertRecord(record: MemoryRecordEntity): Long = memory.insertRecordWithIndex(record)

    override suspend fun updateRecord(updated: MemoryRecordEntity, before: MemoryRecordEntity, reason: Int, now: Long) {
        memory.updateRecordWithIndex(updated, MemorySnapshot.toJson(before), reason, now)
    }

    override suspend fun addSource(source: MemorySourceEntity) {
        memory.insertSources(listOf(source))
    }

    override suspend fun addLink(link: MemoryLinkEntity) {
        memory.insertLinks(listOf(link))
    }

    override suspend fun markEmbeddingStale(memoryId: Long) {
        memory.markEmbeddingsStale(memoryId)
    }

    override suspend fun queueEmbedding(memoryId: Long, now: Long) {
        EmbeddingTasks.enqueue(aux, memoryId, now)
    }

    override suspend fun advanceWatermark(sourceKey: String, recordId: Long, time: Long, now: Long) {
        MemoryWatermarkStore(aux).advance(sourceKey, recordId, time, now)
    }

    override suspend fun finishTask(taskId: Long, now: Long) {
        val task = aux.taskById(taskId) ?: return
        aux.updateTask(task.copy(status = MemoryTaskStatus.DONE, errorReason = null, updatedAt = now))
    }

    override suspend fun failTask(taskId: Long, reason: String, now: Long, giveUp: Boolean) {
        val task = aux.taskById(taskId) ?: return
        aux.updateTask(
            task.copy(
                status = if (giveUp) MemoryTaskStatus.FAILED else MemoryTaskStatus.PENDING,
                retryCount = task.retryCount + 1,
                errorReason = reason,
                updatedAt = now,
            ),
        )
    }

    override suspend fun waitingTasks(): List<MemoryTaskEntity> = aux.tasksWithPayload(
        MemoryTaskType.SUMMARIZE,
        MemoryTaskStatus.PENDING,
        "%\"stage\":\"" + MemoryTaskPayload.STAGE_CANDIDATES + "\"%",
    )
}
