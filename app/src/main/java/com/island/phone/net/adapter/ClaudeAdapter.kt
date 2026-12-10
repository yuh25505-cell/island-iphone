package com.island.phone.net.adapter

import com.island.phone.net.ApiAdapter
import com.island.phone.net.ApiConfig
import com.island.phone.net.ApiErrorKind
import com.island.phone.net.ApiException
import com.island.phone.net.ApiFormat
import com.island.phone.net.ChatEvent
import com.island.phone.net.ChatImage
import com.island.phone.net.ChatRequest
import com.island.phone.net.ChatRole
import com.island.phone.net.FormatTier
import com.island.phone.net.activeTier
import com.island.phone.net.buildPost
import com.island.phone.net.completeChatUrl
import com.island.phone.net.errorFromJson
import com.island.phone.net.parseJson
import com.island.phone.net.textOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

internal class ClaudeAdapter : ApiAdapter {

    private class Turn(val role: String, val text: StringBuilder, val images: MutableList<ChatImage>)

    override fun buildRequest(config: ApiConfig, request: ChatRequest, stream: Boolean): Request {
        val systemText = (listOfNotNull(request.system) +
            request.messages.filter { it.role == ChatRole.SYSTEM }.map { it.text })
            .filter { it.isNotBlank() }
            .joinToString("\n\n")

        val merged = mutableListOf<Turn>()
        request.messages.filter { it.role != ChatRole.SYSTEM }.forEach { message ->
            val role = if (message.role == ChatRole.USER) "user" else "assistant"
            val last = merged.lastOrNull()
            if (last != null && last.role == role) {
                last.text.append("\n\n").append(message.text)
                last.images.addAll(message.images)
            } else {
                merged.add(Turn(role, StringBuilder(message.text), message.images.toMutableList()))
            }
        }
        val messages = JSONArray()
        merged.forEach { turn ->
            messages.put(JSONObject().put("role", turn.role).put("content", contentOf(turn)))
        }

        val body = JSONObject()
            .put("model", config.model)
            .put("max_tokens", request.maxTokens ?: DEFAULT_MAX_TOKENS)
            .put("messages", messages)
            .put("stream", stream)
        if (systemText.isNotEmpty()) body.put("system", systemText)
        request.temperature?.let { body.put("temperature", it) }

        // 格式保障：第 1 档用工具调用加强制选中。Claude 没有「只保证 JSON」的开关，第 2 档不处理
        val structure = request.structure
        if (structure != null && config.activeTier(request) == FormatTier.STRUCTURED) {
            val tool = JSONObject()
                .put("name", TOOL_NAME)
                .put("description", "Return the result in the required structure.")
                .put("input_schema", JSONObject(structure.schema))
            body.put("tools", JSONArray().put(tool))
            body.put("tool_choice", JSONObject().put("type", "tool").put("name", TOOL_NAME))
        }

        val headers = linkedMapOf(
            "x-api-key" to config.apiKey,
            "Authorization" to "Bearer ${config.apiKey}",
            "anthropic-version" to "2023-06-01",
            "Accept" to if (stream) "text/event-stream" else "application/json",
        )
        headers.putAll(config.extraHeaders)
        return buildPost(completeChatUrl(ApiFormat.CLAUDE, config.baseUrl), body, headers)
    }

    // 没带图就是一段文字；带图时图片在前、文字在后
    private fun contentOf(turn: Turn): Any {
        if (turn.images.isEmpty()) return turn.text.toString()
        val parts = JSONArray()
        turn.images.forEach {
            val source = JSONObject().put("type", "base64").put("media_type", it.mime).put("data", it.base64)
            parts.put(JSONObject().put("type", "image").put("source", source))
        }
        parts.put(JSONObject().put("type", "text").put("text", turn.text.toString()))
        return parts
    }

    override fun parseChunk(eventName: String?, data: String): List<ChatEvent> {
        val trimmed = data.trim()
        if (trimmed.isEmpty() || trimmed == "[DONE]") return emptyList()
        val json = parseJson(trimmed)
        val type = json.textOrNull("type") ?: eventName.orEmpty()
        if (type == "error") {
            throw errorFromJson(json) ?: ApiException(ApiErrorKind.SERVER, null, "服务返回了错误")
        }
        errorFromJson(json)?.let { throw it }
        return when (type) {
            "content_block_delta" -> {
                val delta = json.optJSONObject("delta") ?: return emptyList()
                // 工具调用的结果是一段一段的 JSON 文字，和普通文字一样收起来
                val piece = when (delta.textOrNull("type")) {
                    "text_delta" -> delta.textOrNull("text")
                    "input_json_delta" -> delta.textOrNull("partial_json")
                    else -> null
                }
                if (piece != null) listOf(ChatEvent.Delta(piece)) else emptyList()
            }
            "message_delta" -> {
                json.optJSONObject("delta")?.textOrNull("stop_reason")
                    ?.let { listOf(ChatEvent.Done(it)) } ?: emptyList()
            }
            "message_stop" -> listOf(ChatEvent.Done(null))
            else -> emptyList()
        }
    }

    override fun parseFull(body: String): List<ChatEvent> {
        val json = parseJson(body)
        if (json.textOrNull("type") == "error") {
            throw errorFromJson(json) ?: ApiException(ApiErrorKind.SERVER, null, "服务返回了错误")
        }
        errorFromJson(json)?.let { throw it }
        val text = StringBuilder()
        val blocks = json.optJSONArray("content")
        if (blocks != null) {
            for (i in 0 until blocks.length()) {
                val block = blocks.optJSONObject(i) ?: continue
                when (block.textOrNull("type")) {
                    "text" -> block.textOrNull("text")?.let { text.append(it) }
                    "tool_use" -> block.optJSONObject("input")?.let { text.append(it.toString()) }
                    else -> Unit
                }
            }
        }
        val events = mutableListOf<ChatEvent>()
        if (text.isNotEmpty()) events.add(ChatEvent.Delta(text.toString()))
        events.add(ChatEvent.Done(json.textOrNull("stop_reason")))
        return events
    }

    private companion object {
        const val DEFAULT_MAX_TOKENS = 4096
        const val TOOL_NAME = "reply"
    }
}
