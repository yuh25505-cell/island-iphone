package com.island.phone.ai.memory.write

import com.island.phone.data.db.memory.MemoryRecordEntity

// 一条记忆改动之前的样子，写成 JSON 文字存进 memory_versions，给以后的「撤销」用。
// 自己拼文字，不用安卓自带的 JSON 工具，这样电脑上的测试也能直接跑。
// 人物、主题这类本身就是 JSON 数组的字段，原样当文字存，不拆开。
object MemorySnapshot {

    fun toJson(r: MemoryRecordEntity): String {
        val sb = StringBuilder()
        var first = true
        fun field(name: String, raw: String) {
            if (!first) sb.append(',')
            first = false
            sb.append('"').append(name).append("\":").append(raw)
        }
        fun number(name: String, value: Any?) = field(name, value?.toString() ?: "null")
        fun text(name: String, value: String?) = field(name, if (value == null) "null" else jsonQuote(value))

        sb.append('{')
        number("id", r.id)
        number("ownerScope", r.ownerScope)
        number("ownerId", r.ownerId)
        number("visibility", r.visibility)
        text("sourceApp", r.sourceApp)
        text("sourceType", r.sourceType)
        number("eventTimeStart", r.eventTimeStart)
        number("eventTimeEnd", r.eventTimeEnd)
        number("recordedAt", r.recordedAt)
        number("updatedAt", r.updatedAt)
        number("timePrecision", r.timePrecision)
        text("timezone", r.timezone)
        text("content", r.content)
        text("summary", r.summary)
        text("peopleIds", r.peopleIds)
        text("placeIds", r.placeIds)
        text("topicTags", r.topicTags)
        number("importance", r.importance)
        number("confidence", r.confidence)
        number("memoryType", r.memoryType)
        number("status", r.status)
        number("validFrom", r.validFrom)
        number("validTo", r.validTo)
        text("embeddingModelId", r.embeddingModelId)
        number("embeddingVersion", r.embeddingVersion)
        text("contentHash", r.contentHash)
        number("supersedesId", r.supersedesId)
        text("relatedMemoryIds", r.relatedMemoryIds)
        number("editedByUser", r.editedByUser)
        number("version", r.version)
        text("feeling", r.feeling)
        text("timeBasis", r.timeBasis)
        text("rawTimeText", r.rawTimeText)
        number("needsCalendarLink", r.needsCalendarLink)
        text("commitmentData", r.commitmentData)
        text("uncertainty", r.uncertainty)
        sb.append('}')
        return sb.toString()
    }

    private fun jsonQuote(s: String): String {
        val sb = StringBuilder()
        sb.append('"')
        for (ch in s) {
            when {
                ch == '"' -> sb.append("\\\"")
                ch == '\\' -> sb.append("\\\\")
                ch == '\n' -> sb.append("\\n")
                ch == '\r' -> sb.append("\\r")
                ch == '\t' -> sb.append("\\t")
                ch < ' ' -> sb.append("\\u").append(String.format("%04x", ch.code))
                else -> sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }
}
