package com.island.phone.data.worldbook

import android.util.JsonReader
import android.util.JsonToken

// 从文件里读出来的一个条目（通用格式，不带任何岛屿机自己的东西）
data class ParsedWorldbookEntry(
    val title: String,
    val body: String,
    val keywords: List<String>,
    val enabled: Boolean,
    val constant: Boolean,
)

// 读出一个条目就交给它；书名、整本书的分类读到了也交给它（可能在条目前面，也可能在后面）。
// 文件里没有分类就不会调用 setCategory
interface WorldbookSink {
    suspend fun setName(name: String)
    suspend fun addEntry(entry: ParsedWorldbookEntry)
    suspend fun setCategory(category: String) {}
}

// 读市面上常见的世界书 json，边读边交给 sink，不把整个文件读进内存。认这几种长相：
// 1. 酒馆的世界书：{ "entries": { "0": {...}, "1": {...} } }，条目是一个以编号为名字的对象
// 2. 条目是数组：{ "entries": [ {...}, {...} ] }，或者整个文件就是一个条目数组
// 3. 角色卡里自带的世界书：{ "data": { "character_book": { "entries": [...] } } }，或者直接是 character_book
// 最外层如果有 "category"，是岛屿机导出时带上的整本书分类（别的软件会忽略它）
// 条目里的字段按常见叫法认：正文 content，标题 comment / name / title，关键词 key / keys，
// 常驻 constant，停用 disable，启用 enabled。认不出的字段一律跳过
object WorldbookFileParser {
    private const val MAX_DEPTH = 4

    // 读到了世界书的结构就返回真（哪怕里面没有条目）；这个文件不是世界书返回假
    suspend fun parse(reader: JsonReader, sink: WorldbookSink): Boolean = readContainer(reader, sink, 0)

    private suspend fun readContainer(reader: JsonReader, sink: WorldbookSink, depth: Int): Boolean {
        var found = false
        when (reader.peek()) {
            JsonToken.BEGIN_ARRAY -> found = readEntryCollection(reader, sink)
            JsonToken.BEGIN_OBJECT -> {
                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "name" -> {
                            val text = readText(reader)
                            if (!text.isNullOrBlank()) sink.setName(text)
                        }
                        "category" -> {
                            val text = readText(reader)
                            if (depth == 0 && !text.isNullOrBlank()) sink.setCategory(text)
                        }
                        "entries" -> if (readEntryCollection(reader, sink)) found = true
                        "data", "character_book" -> {
                            if (depth < MAX_DEPTH && reader.peek() == JsonToken.BEGIN_OBJECT) {
                                if (readContainer(reader, sink, depth + 1)) found = true
                            } else {
                                reader.skipValue()
                            }
                        }
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()
            }
            else -> reader.skipValue()
        }
        return found
    }

    // 条目集合：对象（名字是编号）或数组，都是一个一个读
    private suspend fun readEntryCollection(reader: JsonReader, sink: WorldbookSink): Boolean {
        when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> {
                reader.beginObject()
                while (reader.hasNext()) {
                    reader.nextName()
                    readOneEntry(reader, sink)
                }
                reader.endObject()
                return true
            }
            JsonToken.BEGIN_ARRAY -> {
                reader.beginArray()
                while (reader.hasNext()) readOneEntry(reader, sink)
                reader.endArray()
                return true
            }
            else -> {
                reader.skipValue()
                return false
            }
        }
    }

    private suspend fun readOneEntry(reader: JsonReader, sink: WorldbookSink) {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue()
            return
        }
        @Suppress("UNCHECKED_CAST")
        val map = readTree(reader) as? Map<String, Any?> ?: return
        val entry = toEntry(map) ?: return
        sink.addEntry(entry)
    }

    private fun toEntry(map: Map<String, Any?>): ParsedWorldbookEntry? {
        val body = firstText(map["content"], map["body"], map["text"]) ?: ""
        val keywords = keywordList(map["key"] ?: map["keys"])
        val title = (firstText(map["comment"], map["name"], map["title"]) ?: keywords.firstOrNull() ?: "").trim()
        if (title.isEmpty() && body.isBlank()) return null
        val disable = map["disable"]
        val enabledFlag = map["enabled"]
        val enabled = when {
            disable is Boolean -> !disable
            enabledFlag is Boolean -> enabledFlag
            else -> true
        }
        return ParsedWorldbookEntry(
            title = title,
            body = body,
            keywords = keywords,
            enabled = enabled,
            constant = map["constant"] == true,
        )
    }

    private fun firstText(vararg values: Any?): String? {
        for (value in values) {
            val text = textOf(value)
            if (!text.isNullOrBlank()) return text
        }
        return null
    }

    private fun textOf(value: Any?): String? = when (value) {
        is String -> value
        is Double -> if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
        is Boolean -> value.toString()
        else -> null
    }

    // 关键词可能是数组，也可能是用逗号隔开的一整段字
    private fun keywordList(value: Any?): List<String> {
        val raw: List<String> = when (value) {
            is List<*> -> value.mapNotNull { textOf(it) }
            is String -> value.split(',', '，', '、', '\n')
            else -> emptyList()
        }
        return raw.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }

    // 把一个小对象整个读成「名字对内容」的表；只用在单个条目上，条目本身不大
    private fun readTree(reader: JsonReader): Any? = when (reader.peek()) {
        JsonToken.BEGIN_OBJECT -> {
            val map = LinkedHashMap<String, Any?>()
            reader.beginObject()
            while (reader.hasNext()) {
                val name = reader.nextName()
                map[name] = readTree(reader)
            }
            reader.endObject()
            map
        }
        JsonToken.BEGIN_ARRAY -> {
            val list = ArrayList<Any?>()
            reader.beginArray()
            while (reader.hasNext()) list.add(readTree(reader))
            reader.endArray()
            list
        }
        JsonToken.STRING -> reader.nextString()
        JsonToken.NUMBER -> {
            val text = reader.nextString()
            text.toDoubleOrNull() ?: text
        }
        JsonToken.BOOLEAN -> reader.nextBoolean()
        JsonToken.NULL -> {
            reader.nextNull()
            null
        }
        else -> {
            reader.skipValue()
            null
        }
    }

    private fun readText(reader: JsonReader): String? = when (reader.peek()) {
        JsonToken.STRING, JsonToken.NUMBER -> reader.nextString()
        JsonToken.NULL -> {
            reader.nextNull()
            null
        }
        else -> {
            reader.skipValue()
            null
        }
    }
}
