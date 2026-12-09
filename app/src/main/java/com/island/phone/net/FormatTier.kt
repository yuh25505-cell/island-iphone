package com.island.phone.net

// 格式保障的四个选项。自动 = 按「测试连接」时探测到的档位来；其余三档是真正用的档位。
// 依据《07_输出格式总表》第八部分
enum class FormatTier(val key: String, val label: String, val level: Int) {
    AUTO("auto", "自动", 0),
    STRUCTURED("structured", "结构化输出", 1),
    JSON_MODE("json", "JSON 模式", 2),
    PLAIN("plain", "纯文字", 3),
    ;

    companion object {
        fun fromKey(key: String?): FormatTier = values().firstOrNull { it.key == key } ?: AUTO
    }
}

// 一次请求要求的输出结构：schema 是 JSON Schema 文字。第 1 档把它交给接口，第 2、3 档不用。
// 每个任务自己的结构在各 App 接入时再写，这里只给探测用的和两个外层写法
class OutputStructure(val name: String, val schema: String)

object OutputStructures {
    val PROBE = OutputStructure(
        "probe",
        """{"type":"object","properties":{"ok":{"type":"boolean"}},"required":["ok"]}""",
    )

    // 外层只存在于请求结构里：聊天类用 messages，数组类任务用 list
    private fun wrapped(key: String) = OutputStructure(
        key,
        """{"type":"object","properties":{"$key":{"type":"array","items":{"type":"object"}}},"required":["$key"]}""",
    )

    val CHAT_MESSAGES = wrapped("messages")
    val LIST = wrapped("list")

    // 记忆总结：根是 items
    val MEMORY_ITEMS = wrapped("items")
}

// 这次请求真正用哪一档：没要求结构、或档位是纯文字/自动，就是纯文字
internal fun ApiConfig.activeTier(request: ChatRequest): FormatTier {
    if (request.structure == null) return FormatTier.PLAIN
    return when (formatTier) {
        FormatTier.STRUCTURED -> FormatTier.STRUCTURED
        FormatTier.JSON_MODE -> FormatTier.JSON_MODE
        else -> FormatTier.PLAIN
    }
}
