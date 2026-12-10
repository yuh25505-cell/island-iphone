package com.island.phone.net.adapter

import com.island.phone.net.ApiAdapter
import com.island.phone.net.ApiConfig
import com.island.phone.net.ApiFormat
import com.island.phone.net.ChatEvent
import com.island.phone.net.ChatMessage
import com.island.phone.net.ChatRequest
import com.island.phone.net.FormatTier
import com.island.phone.net.activeTier
import com.island.phone.net.buildPost
import com.island.phone.net.completeChatUrl
import com.island.phone.net.errorFromJson
import com.island.phone.net.parseJson
import com.island.phone.net.roleName
import com.island.phone.net.textOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

internal class OpenAiAdapter : ApiAdapter {

    override fun buildRequest(config: ApiConfig, request: ChatRequest, stream: Boolean): Request {
        val messages = JSONArray()
        request.system?.takeIf { it.isNotBlank() }?.let {
            messages.put(JSONObject().put("role", "system").put("content", it))
        }
        request.messages.forEach {
            messages.put(JSONObject().put("role", roleName(it.role)).put("content", contentOf(it)))
        }
        val body = JSONObject()
            .put("model", config.model)
            .put("messages", messages)
            .put("stream", stream)
        request.temperature?.let { body.put("temperature", it) }
        request.maxTokens?.let { body.put("max_tokens", it) }

        // 格式保障：第 1 档把结构交给接口，第 2 档只打开「保证 JSON」的开关
        val structure = request.structure
        when (config.activeTier(request)) {
            FormatTier.STRUCTURED -> if (structure != null) {
                val schema = JSONObject().put("name", structure.name).put("schema", JSONObject(structure.schema))
                body.put("response_format", JSONObject().put("type", "json_schema").put("json_schema", schema))
            }
            FormatTier.JSON_MODE -> body.put("response_format", JSONObject().put("type", "json_object"))
            else -> Unit
        }

        val headers = linkedMapOf(
            "Authorization" to "Bearer ${config.apiKey}",
            "Accept" to if (stream) "text/event-stream" else "application/json",
        )
        headers.putAll(config.extraHeaders)
        return buildPost(completeChatUrl(ApiFormat.OPENAI, config.baseUrl), body, headers)
    }

    // 没带图就是一段文字；带图时换成「文字 + 图片」的数组
    private fun contentOf(message: ChatMessage): Any {
        if (message.images.isEmpty()) return message.text
        val parts = JSONArray().put(JSONObject().put("type", "text").put("text", message.text))
        message.images.forEach {
            val url = JSONObject().put("url", "data:${it.mime};base64,${it.base64}")
            parts.put(JSONObject().put("type", "image_url").put("image_url", url))
        }
        return parts
    }

    override fun parseChunk(eventName: String?, data: String): List<ChatEvent> {
        val trimmed = data.trim()
        if (trimmed == "[DONE]") return listOf(ChatEvent.Done(null))
        if (trimmed.isEmpty()) return emptyList()
        val json = parseJson(trimmed)
        errorFromJson(json)?.let { throw it }
        val choice = json.optJSONArray("choices")?.optJSONObject(0) ?: return emptyList()
        val events = mutableListOf<ChatEvent>()
        choice.optJSONObject("delta")?.textOrNull("content")?.let { events.add(ChatEvent.Delta(it)) }
        choice.textOrNull("finish_reason")?.let { events.add(ChatEvent.Done(it)) }
        return events
    }

    override fun parseFull(body: String): List<ChatEvent> {
        val json = parseJson(body)
        errorFromJson(json)?.let { throw it }
        val choice = json.optJSONArray("choices")?.optJSONObject(0) ?: return emptyList()
        val events = mutableListOf<ChatEvent>()
        choice.optJSONObject("message")?.textOrNull("content")?.let { events.add(ChatEvent.Delta(it)) }
        events.add(ChatEvent.Done(choice.textOrNull("finish_reason")))
        return events
    }
}
