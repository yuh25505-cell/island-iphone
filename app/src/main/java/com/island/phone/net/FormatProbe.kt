package com.island.phone.net

import kotlinx.coroutines.CancellationException

// 测试连接时顺带探测这个接口支持哪一档：先试结构化输出，再试 JSON 模式，都不行就是纯文字。
// 不按模型名字猜：中转站的能力和官方不一样，只看真实请求有没有交出合格的结果。
// Claude 没有「只保证 JSON」的开关，只试第 1 档
object FormatProbe {

    suspend fun probe(base: ApiConfig, client: ChatClient = ChatClient()): FormatTier {
        val order = if (base.format == ApiFormat.CLAUDE) {
            listOf(FormatTier.STRUCTURED)
        } else {
            listOf(FormatTier.STRUCTURED, FormatTier.JSON_MODE)
        }
        for (tier in order) {
            if (works(base, tier, client)) return tier
        }
        return FormatTier.PLAIN
    }

    private suspend fun works(base: ApiConfig, tier: FormatTier, client: ChatClient): Boolean {
        val config = base.copy(stream = false, formatTier = tier, temperature = null)
        val request = ChatRequest(
            messages = listOf(ChatMessage(ChatRole.USER, "Reply with a JSON object: {\"ok\": true}")),
            maxTokens = 300,
            structure = OutputStructures.PROBE,
        )
        val text = StringBuilder()
        return try {
            client.chat(config, request, maxRetries = 0, record = false).collect {
                if (it is ChatEvent.Delta) text.append(it.text)
            }
            isProbeReply(text.toString())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    // 整段回复就是一个带 ok 的 JSON 对象才算成功，前后多了字或代码块都不算
    internal fun isProbeReply(text: String): Boolean {
        val t = text.trim()
        if (!t.startsWith("{") || !t.endsWith("}")) return false
        return Regex("\"ok\"\\s*:\\s*(true|false)").containsMatchIn(t)
    }
}
