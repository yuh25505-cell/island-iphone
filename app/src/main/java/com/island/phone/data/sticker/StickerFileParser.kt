package com.island.phone.data.sticker

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.util.JsonReader
import android.util.JsonToken
import java.io.InputStream
import java.io.InputStreamReader
import java.io.PushbackInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

// 读表情包文件，支持两种：
// 1. json：{ library:{name}, emojis:[{name, description, url / imageData / originalUrl}] }，图片可以是内嵌的 data 图，也可以是网址
// 2. docx：一行一个「名字：网址」，一行里也可以连着好几个「名字：网址」；没有网址的短行当分组标题
object StickerFileParser {
    class Entry(
        val name: String,
        val description: String,
        val group: String,
        val url: String?,
        val bytes: ByteArray?,
        val key: String,
    ) {
        fun inGroup(value: String) = Entry(name, description, value, url, bytes, key)
    }

    class Parsed(val title: String, val entries: List<Entry>)

    fun parse(context: Context, uri: Uri): Parsed? {
        val resolver = context.contentResolver
        val head = resolver.openInputStream(uri)?.use { stream ->
            val buffer = ByteArray(2)
            val read = stream.read(buffer)
            if (read < 2) ByteArray(0) else buffer
        } ?: return null
        val title = baseTitle(displayName(context, uri))
        val isZip = head.size == 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
        return resolver.openInputStream(uri)?.use { stream ->
            if (isZip) parseDocx(stream, title) else parseJson(stream, title)
        }
    }

    private fun displayName(context: Context, uri: Uri): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0).orEmpty() else ""
            }
        }.getOrNull().orEmpty()
    }

    private fun baseTitle(fileName: String): String {
        val noExt = fileName.substringBeforeLast('.', fileName)
        return StickerNames.cleanGroup(noExt).ifEmpty { "导入的表情包" }
    }

    // ---------- docx ----------

    private fun parseDocx(input: InputStream, fallbackTitle: String): Parsed? {
        var xml: String? = null
        ZipInputStream(input.buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    xml = zip.readBytes().toString(Charsets.UTF_8)
                    break
                }
                entry = zip.nextEntry
            }
        }
        val text = xml ?: return null
        return parseDocxXml(text, fallbackTitle)
    }

    private val TOKEN = Regex("<w:t(?:\\s[^>]*)?>(.*?)</w:t>|<w:br\\s*/?>|<w:tab\\s*/?>", RegexOption.DOT_MATCHES_ALL)

    // 网址只认英文字符，碰到中文、全角标点、不换行空格就断开；同一行里紧跟着的下一个网址另算一条
    private val URL = Regex("https?://(?:(?!https?://)[A-Za-z0-9\\-._~:/?#\\[\\]@!$&'()*+,;=%])+")
    private val SEPARATORS = charArrayOf('：', ':', '；', ';', '、', '，', ',', ' ', '\u00A0', '\u3000')

    // 单独拿出来，不依赖安卓，方便写测试
    fun parseDocxXml(xml: String, fallbackTitle: String): Parsed? {
        val entries = ArrayList<Entry>()
        var group = fallbackTitle
        for (paragraph in xml.split("</w:p>")) {
            val builder = StringBuilder()
            for (m in TOKEN.findAll(paragraph)) {
                val inner = m.groups[1]
                if (inner != null) builder.append(unescape(inner.value)) else builder.append('\n')
            }
            for (line in builder.toString().split('\n')) {
                val t = line.trim()
                if (t.isEmpty()) continue
                val urls = URL.findAll(t).toList()
                if (urls.isEmpty()) {
                    if (isHeading(t)) {
                        val g = StickerNames.cleanGroup(t)
                        if (g.isNotEmpty()) group = g
                    }
                    continue
                }
                // 每个网址前面、上一个网址后面的那段字就是它的名字
                var start = 0
                for (m in urls) {
                    val before = t.substring(start, m.range.first).trim().trim(*SEPARATORS).trim()
                    val name = StickerNames.clean(before)
                    val url = m.value.trimEnd('.', ',', ')', ';', '!', '?', '\'')
                    entries.add(Entry(name, "", group, url, null, url))
                    start = m.range.last + 1
                }
            }
        }
        if (entries.isEmpty()) return null
        return Parsed(fallbackTitle, entries)
    }

    private fun isHeading(t: String): Boolean =
        t.length <= 40 && !t.contains('禁') && !t.contains("二传") && !t.contains("二贩")

    private fun unescape(s: String): String = s
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")

    // ---------- json ----------

    private fun parseJson(input: InputStream, fallbackTitle: String): Parsed? {
        val reader = JsonReader(InputStreamReader(skipBom(input), Charsets.UTF_8))
        reader.isLenient = true
        val raw = ArrayList<Entry>()
        var library = ""
        try {
            when (reader.peek()) {
                JsonToken.BEGIN_ARRAY -> readEmojis(reader, raw)
                JsonToken.BEGIN_OBJECT -> {
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "library" -> library = readLibraryName(reader)
                            "emojis" -> readEmojis(reader, raw)
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                }
                else -> return null
            }
        } catch (e: Exception) {
            if (raw.isEmpty()) return null
        } finally {
            runCatching { reader.close() }
        }
        if (raw.isEmpty()) return null
        val title = StickerNames.cleanGroup(library).ifEmpty { fallbackTitle }
        return Parsed(title, raw.map { it.inGroup(title) })
    }

    private fun skipBom(input: InputStream): InputStream {
        val pushback = PushbackInputStream(input.buffered(), 3)
        val head = ByteArray(3)
        val read = pushback.read(head)
        val bom = read == 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() && head[2] == 0xBF.toByte()
        if (!bom && read > 0) pushback.unread(head, 0, read)
        return pushback
    }

    private fun readString(r: JsonReader): String = when (r.peek()) {
        JsonToken.STRING, JsonToken.NUMBER -> r.nextString()
        JsonToken.NULL -> {
            r.nextNull()
            ""
        }
        else -> {
            r.skipValue()
            ""
        }
    }

    private fun readLibraryName(r: JsonReader): String {
        if (r.peek() != JsonToken.BEGIN_OBJECT) {
            r.skipValue()
            return ""
        }
        var name = ""
        r.beginObject()
        while (r.hasNext()) {
            if (r.nextName() == "name") name = readString(r) else r.skipValue()
        }
        r.endObject()
        return name
    }

    private fun readEmojis(r: JsonReader, out: MutableList<Entry>) {
        r.beginArray()
        while (r.hasNext()) {
            if (r.peek() != JsonToken.BEGIN_OBJECT) {
                r.skipValue()
                continue
            }
            var name = ""
            var description = ""
            var url = ""
            var data = ""
            var original = ""
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "name" -> name = readString(r)
                    "description" -> description = readString(r)
                    "url" -> url = readString(r)
                    "imageData" -> data = readString(r)
                    "originalUrl" -> original = readString(r)
                    else -> r.skipValue()
                }
            }
            r.endObject()
            toEntry(name, description, url.ifBlank { data }.ifBlank { original })?.let { out.add(it) }
        }
        r.endArray()
    }

    // 名字是一串数字、mmexport 这类自动生成的，又有画面内容时，用画面内容当名字，模型才挑得出来
    private fun toEntry(rawName: String, rawDescription: String, source: String): Entry? {
        val description = StickerNames.cleanDescription(rawDescription)
        val name = if (StickerNames.looksAuto(rawName) && description.isNotEmpty()) {
            StickerNames.clean(description.take(20))
        } else {
            StickerNames.clean(rawName)
        }
        val trimmed = source.trim()
        if (trimmed.startsWith("data:")) {
            val payload = trimmed.substringAfter("base64,", "")
            if (payload.isEmpty()) return null
            val bytes = try {
                Base64.decode(payload, Base64.DEFAULT)
            } catch (e: IllegalArgumentException) {
                return null
            }
            return Entry(name, description, "", null, bytes, "sha1:" + sha1(bytes))
        }
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return Entry(name, description, "", trimmed, null, trimmed)
        }
        return null
    }

    private fun sha1(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
}
