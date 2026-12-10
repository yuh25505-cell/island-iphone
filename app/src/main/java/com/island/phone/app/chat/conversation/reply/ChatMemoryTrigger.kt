package com.island.phone.app.chat.conversation.reply

import com.island.phone.ai.memory.input.MemoryInput
import com.island.phone.ai.memory.input.MemorySummaryRule
import com.island.phone.ai.memory.input.MemoryTrigger
import com.island.phone.ai.memory.summarize.SummarizeResult
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.memory.MemoryOwnerScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex

// P9-1c 第 11 步：一批回复写进数据库后，看这个角色还没总结的聊天够不够用户填的条件，够了就去总结并写进记忆。
// 条数和时间都由用户在屿年记忆设置里填，没填就不自动触发。同一时间只跑一次，正在总结时新的触发直接跳过，下一批回复后再判断
class ChatMemoryTrigger(
    private val db: IslandDatabase,
    private val rule: suspend (charId: Long) -> MemorySummaryRule,
    private val summarize: suspend (MemoryInput) -> SummarizeResult,
    private val write: suspend (taskId: Long) -> Unit,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val running = Mutex()

    suspend fun afterBatch(charId: Long) {
        val summaryRule = rule(charId)
        if (!summaryRule.isSet) return
        if (!running.tryLock()) return
        try {
            val sourceKey = sourceKey(charId)
            val last = db.memoryAuxDao().watermarkOf(sourceKey)?.lastRecordId ?: 0L
            val range = db.messageDao().unsummarizedOfChar(charId, last)
            if (!MemoryTrigger.shouldSummarize(range.count, range.maxTime, clock(), summaryRule)) return
            val input = MemoryInput(
                sourceApp = "chat",
                scene = "chat",
                taskKey = "chat_summary",
                ownerScope = MemoryOwnerScope.CHARACTER,
                ownerId = charId,
                sourceKey = sourceKey,
                fromRecordId = range.minId,
                toRecordId = range.maxId,
                startTime = range.minTime,
                endTime = range.maxTime,
            )
            val result = try {
                summarize(input)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return
            }
            // 总结没成功的，总结那一层已经放进重试队列，这里不再管
            if (result is SummarizeResult.Candidates) write(result.taskId)
        } finally {
            running.unlock()
        }
    }

    companion object {
        fun sourceKey(charId: Long) = "chat:$charId"
    }
}
