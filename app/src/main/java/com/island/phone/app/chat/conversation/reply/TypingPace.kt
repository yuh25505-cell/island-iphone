package com.island.phone.app.chat.conversation.reply

import com.island.phone.data.db.MessageKind

// 模拟真人打字速度：一条消息弹出来之前要「打」多久（毫秒）。短的快，长的慢，有上下限
object TypingPace {
    // 撤回之前停一下，让人来得及看见原来那条
    const val RECALL_MS = 1500L

    // 这一轮第一条之前已经等过模型了，最多再停这么久
    private const val FIRST_MAX_MS = 1500L

    // typed：是不是一个字一个字打出来的话（文字、引用回复）
    fun delayMs(kind: Int, text: String, typed: Boolean, first: Boolean): Long {
        val ms = when {
            kind == MessageKind.STICKER -> 1000L
            kind == MessageKind.IMAGE -> 1800L
            kind == MessageKind.VOICE -> (800L + (units(text) * 220).toLong()).coerceIn(1500L, 8000L)
            !typed -> 1500L
            else -> (500L + (units(text) * 200).toLong()).coerceIn(900L, 8000L)
        }
        return if (first) minOf(ms, FIRST_MAX_MS) else ms
    }

    // 汉字、全角符号算 1 个，英文字母、数字这类算半个
    private fun units(text: String): Double = text.sumOf { if (it.code < 128) 0.5 else 1.0 }
}
