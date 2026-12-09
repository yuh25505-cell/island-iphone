package com.island.phone.ai.memory.embed

import com.island.phone.data.db.memory.MemoryAuxDao
import com.island.phone.data.db.memory.MemoryTaskEntity
import com.island.phone.data.db.memory.MemoryTaskType

// 向量任务在任务队列里的写法：只记是哪条记忆，要向量化的文字到执行时再从记忆表里读最新的
object EmbeddingTasks {
    private val idPattern = Regex("\"memoryId\"\\s*:\\s*(\\d+)")

    fun payloadOf(memoryId: Long): String = "{\"stage\":\"embed\",\"memoryId\":$memoryId}"

    fun memoryIdOf(payload: String): Long? =
        idPattern.find(payload)?.groupValues?.get(1)?.toLongOrNull()

    // 一条记忆写入或正文被改之后，放一个向量任务进队列
    suspend fun enqueue(aux: MemoryAuxDao, memoryId: Long, now: Long): Long =
        aux.insertTask(
            MemoryTaskEntity(
                taskType = MemoryTaskType.EMBED,
                payload = payloadOf(memoryId),
                createdAt = now,
                updatedAt = now,
            ),
        )
}
