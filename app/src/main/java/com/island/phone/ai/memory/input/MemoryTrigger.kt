package com.island.phone.ai.memory.input

// 什么时候该去总结：未总结的消息满 N 条，或者有未总结的消息、并且很久没有新消息。
// 默认值先放这里，实测后再调，以后改成读记忆设置
object MemoryTrigger {
    const val DEFAULT_COUNT = 30
    const val DEFAULT_IDLE_MILLIS = 30 * 60 * 1000L

    fun shouldSummarize(
        unsummarizedCount: Int,
        lastMessageTime: Long,
        now: Long,
        minCount: Int = DEFAULT_COUNT,
        idleMillis: Long = DEFAULT_IDLE_MILLIS,
    ): Boolean {
        if (unsummarizedCount <= 0) return false
        if (unsummarizedCount >= minCount) return true
        return now - lastMessageTime >= idleMillis
    }
}
