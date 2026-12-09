package com.island.phone.ai.memory.input

// 用户自己填的总结规则。没填的那一项就是「不用这一条」，代码里没有任何默认数字。
// count：未总结的消息满多少条就总结；idleMinutes：多少分钟没有新消息就总结
data class MemorySummaryRule(val count: Int? = null, val idleMinutes: Int? = null) {
    // 小于 1 的当作没填
    val validCount: Int? get() = count?.takeIf { it >= 1 }
    val validIdleMinutes: Int? get() = idleMinutes?.takeIf { it >= 1 }

    // 两项都没填，就不会自动总结
    val isSet: Boolean get() = validCount != null || validIdleMinutes != null
}

// 什么时候该去总结：按用户填的规则判断。没有未总结的消息永远不总结
object MemoryTrigger {
    fun shouldSummarize(
        unsummarizedCount: Int,
        lastMessageTime: Long,
        now: Long,
        rule: MemorySummaryRule,
    ): Boolean {
        if (unsummarizedCount <= 0) return false
        val count = rule.validCount
        if (count != null && unsummarizedCount >= count) return true
        val idle = rule.validIdleMinutes
        if (idle != null && now - lastMessageTime >= idle * 60_000L) return true
        return false
    }
}
