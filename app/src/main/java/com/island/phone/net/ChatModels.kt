package com.island.phone.net

enum class ApiFormat { OPENAI, CLAUDE, GEMINI }

enum class ChatRole { SYSTEM, USER, ASSISTANT }

// 跟着一条消息发给模型的图片（识图用），base64 不带前缀
class ChatImage(val mime: String, val base64: String)

data class ChatMessage(val role: ChatRole, val text: String, val images: List<ChatImage> = emptyList())

data class ChatRequest(
    val messages: List<ChatMessage>,
    val system: String? = null,
    val temperature: Double? = null,
    val maxTokens: Int? = null,
    // 要求模型按这个结构输出。空表示不要求；有的话按 ApiConfig.formatTier 决定怎么交给接口
    val structure: OutputStructure? = null,
)

data class ApiConfig(
    val format: ApiFormat,
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val stream: Boolean = true,
    val extraHeaders: Map<String, String> = emptyMap(),
    val temperature: Double? = null,
    val groupId: String = "",
    // 这个接口现在真正用的格式保障档位（自动已经算成具体的一档）
    val formatTier: FormatTier = FormatTier.PLAIN,
    // 向量、重排用的设置。0 表示不传或不限制；批大小已经算成具体数字
    val dimensions: Int = 0,
    val batchSize: Int = 0,
    val maxChars: Int = 0,
    val topN: Int = 0,
    val minScore: Double? = null,
)

sealed interface ChatEvent {
    data class Delta(val text: String) : ChatEvent
    data class Done(val finishReason: String?) : ChatEvent
    data class Retrying(val attempt: Int) : ChatEvent
}

enum class ApiErrorKind(val retryable: Boolean) {
    NETWORK(true),
    TIMEOUT(true),
    RATE_LIMIT(true),
    SERVER(true),
    AUTH(false),
    BAD_URL(false),
    BAD_REQUEST(false),
    PARSE(false),
    EMPTY(false),
}

class ApiException(
    val kind: ApiErrorKind,
    val httpCode: Int?,
    message: String,
    val retryAfterMs: Long? = null,
) : Exception(message)
