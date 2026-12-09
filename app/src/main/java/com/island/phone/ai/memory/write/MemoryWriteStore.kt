package com.island.phone.ai.memory.write

import com.island.phone.data.db.memory.MemoryLinkEntity
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemorySourceEntity
import com.island.phone.data.db.memory.MemoryTaskEntity

// 写入那一步要用到的所有「存取动作」。写入逻辑只认这一层，所以电脑上用假的存取也能把整条流程测一遍。
// 真正的实现是 DbMemoryWriteStore，所有动作都在 atomic 这一个事务里做，中途出错整个回滚。
interface MemoryWriteStore {
    suspend fun <T> atomic(block: suspend () -> T): T

    // 这个归属对象（一个角色或一个群聊）现在还有效的记忆，永远只取一个对象的，不跨角色
    suspend fun liveRecords(scope: Int, ownerId: Long): List<MemoryRecordEntity>

    // 新增一条记忆，同时写入全文索引，返回新编号
    suspend fun insertRecord(record: MemoryRecordEntity): Long

    // 改一条记忆：把改之前的样子存成旧版本，再写入新的，同时重建全文索引
    suspend fun updateRecord(updated: MemoryRecordEntity, before: MemoryRecordEntity, reason: Int, now: Long)

    suspend fun addSource(source: MemorySourceEntity)

    suspend fun addLink(link: MemoryLinkEntity)

    // 正文变了：旧向量标「已过期」，在新向量生成前不参与召回
    suspend fun markEmbeddingStale(memoryId: Long)

    suspend fun queueEmbedding(memoryId: Long, now: Long)

    // 水位只往前走
    suspend fun advanceWatermark(sourceKey: String, recordId: Long, time: Long, now: Long)

    suspend fun finishTask(taskId: Long, now: Long)

    // giveUp 为真：任务内容本身有问题，标「失败」不再等；否则只记原因和次数，任务继续等下一次
    suspend fun failTask(taskId: Long, reason: String, now: Long, giveUp: Boolean)

    // 任务队列里总结成功、等着写入的候选任务
    suspend fun waitingTasks(): List<MemoryTaskEntity>
}
