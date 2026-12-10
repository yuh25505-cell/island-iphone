package com.island.phone.data.sticker

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.util.JsonReader
import android.util.JsonToken
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.PushbackInputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.zip.ZipInputStream

// 读表情包文件。不要求固定的整理格式，能认出什么就收什么：
// 1. docx：一行一个「名字：网址」、一行里连着好几个、表格（名字一格网址一格）、带链接的文字、文档里直接放的图片；
//    没有网址的短行当分组标题；被 Word 换行或塞了空格切断的网址会自动接回去
// 2. json：能找到图片（内嵌图或网址）的地方都收，名字、画面内容、分组名按常见叫法自动认；
//    「名字:网址」字典、一串网址、分了好几个包的，都能读
// 3. txt / md / csv / html 这类纯文字：和 docx 的一行一行读法一样，也认 markdown 链接和 img 标签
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

    private enum class Kind { EMPTY, ZIP, JSON, TEXT }

    private const val HEAD_SIZE = 8192
    private const val MAX_TEXT = 40 * 1024 * 1024
    private const val MAX_IMAGE = 15 * 1024 * 1024
    private const val MAX_MEDIA_TOTAL = 150L * 1024 * 1024
    private const val MAX_DEPTH = 12

    fun parse(context: Context, uri: Uri): Parsed? {
        val resolver = context.contentResolver
        val title = baseTitle(displayName(context, uri))
        val kind = resolver.openInputStream(uri)?.use { sniff(it) } ?: return null

        fun <T> withUri(block: (InputStream) -> T?): T? = resolver.openInputStream(uri)?.use { block(it) }

        return when (kind) {
            Kind.EMPTY -> null
            Kind.ZIP -> withUri { parseDocx(it, title) }
            // 以 [ 开头的 markdown 链接也可能被当成 json，读不出来就按文字再读一遍
            Kind.JSON -> withUri { parseJson(it, title) } ?: withUri { parseText(it, title) }
            Kind.TEXT -> withUri { parseText(it, title) }
        }
    }

    private fun sniff(input: InputStream): Kind {
        val head = ByteArray(HEAD_SIZE)
        var n = 0
        while (n < HEAD_SIZE) {
            val r = input.read(head, n, HEAD_SIZE - n)
            if (r < 0) break
            n += r
        }
        if (n == 0) return Kind.EMPTY
        if (n >= 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) return Kind.ZIP
        var i = 0
        if (n >= 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() && head[2] == 0xBF.toByte()) i = 3
        while (i < n) {
            val b = head[i].toInt()
            if (b == ' '.code || b == '\n'.code || b == '\r'.code || b == '\t'.code) i++ else break
        }
        if (i < n && (head[i] == '{'.code.toByte() || head[i] == '['.code.toByte())) return Kind.JSON
        return Kind.TEXT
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

    // =====================================================================
    // 一行一行读（docx、txt 共用）
    // =====================================================================

    private class Span(val start: Int, val end: Int, val url: String)

    private val SEPARATORS = charArrayOf('：', ':', '；', ';', '、', '，', ',', ' ', '\u00A0', '\u3000')
    private val CELL_SEP = Regex("[\t|,]")
    private val IMAGE_EXT = Regex("\\.(jpe?g|png|gif|webp|bmp|heic|heif|avif)$", RegexOption.IGNORE_CASE)
    private val MD_LINK = Regex("!?\\[([^\\]]*)]\\(\\s*(https?://[^)\\s]+)[^)]*\\)")
    private val HTML_IMG = Regex("<img\\b[^>]*?\\bsrc\\s*=\\s*[\"'](https?://[^\"']+)[\"'][^>]*>", RegexOption.IGNORE_CASE)
    private val HTML_ALT = Regex("\\balt\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
    private val LEADING = Regex("^(?:#{1,6}\\s*|[-*•·]\\s+|\\d{1,3}[.、)）]\\s*)")
    private val WARNINGS = listOf("禁", "二传", "二贩", "转载", "盗图", "挡灾", "去死", "所有文件", "仅供", "版权", "声明")

    private fun isUrlChar(c: Char): Boolean {
        val code = c.code
        if (code < 33 || code > 126) return false
        return when (c) {
            '<', '>', '"', '\\', '^', '`', '{', '}', '|' -> false
            else -> true
        }
    }

    private fun indexOfScheme(t: String, from: Int): Int {
        var i = from
        while (true) {
            val h = t.indexOf("http", i, ignoreCase = true)
            if (h < 0) return -1
            if (t.startsWith("http://", h, true) || t.startsWith("https://", h, true)) return h
            i = h + 4
        }
    }

    private fun endsWithImageExt(url: CharSequence): Boolean {
        val path = url.toString().substringBefore('?').substringBefore('#')
        return IMAGE_EXT.containsMatchIn(path)
    }

    // 网址中间被塞进一个空格（Word 常这样）：网址还没写到图片后缀，后面紧跟的那段英文又不像下一条的开头，就接上
    private fun shouldJoin(soFar: CharSequence, t: String, from: Int): Boolean {
        if (endsWithImageExt(soFar)) return false
        var e = from
        while (e < t.length && isUrlChar(t[e])) e++
        if (e == from) return false
        val run = t.substring(from, e)
        if (run.contains("://") || run.endsWith(":")) return false
        if (e < t.length && t[e] == '：') return false
        return true
    }

    // 网址只认英文字符，碰到中文、全角标点就断开；同一行里紧跟着的下一个网址另算一条
    private fun findUrls(t: String): List<Span> {
        val out = ArrayList<Span>()
        var i = 0
        while (i < t.length) {
            val s = indexOfScheme(t, i)
            if (s < 0) break
            var j = s
            val sb = StringBuilder()
            while (j < t.length) {
                val c = t[j]
                if (isUrlChar(c)) {
                    if (j > s && (t.startsWith("http://", j, true) || t.startsWith("https://", j, true))) break
                    sb.append(c)
                    j++
                } else if ((c == ' ' || c == '\u00A0') && shouldJoin(sb, t, j + 1)) {
                    j++
                } else {
                    break
                }
            }
            out.add(Span(s, j, sb.toString().trimEnd('.', ',', ')', ';', '!', '?', '\'')))
            i = if (j > s) j else s + 1
        }
        return out
    }

    // 一个网址被硬换行切成两行：上一行的网址一直写到行尾、还没到图片后缀，下一行开头那段像网址的后半截，就接起来
    private fun joinBrokenUrls(lines: List<String>): List<String> {
        val out = ArrayList<String>()
        for (line in lines) {
            if (out.isNotEmpty()) {
                val prev = out[out.size - 1].trimEnd()
                val spans = findUrls(prev)
                val last = spans.lastOrNull()
                if (last != null && last.end == prev.length && !endsWithImageExt(last.url)) {
                    var e = 0
                    while (e < line.length && isUrlChar(line[e])) e++
                    val run = line.substring(0, e)
                    val nextIsName = e < line.length && line[e] == '：'
                    if (run.isNotEmpty() && !run.contains("://") && !run.endsWith(":") && !nextIsName &&
                        run.any { it in "/=?&%." }
                    ) {
                        out[out.size - 1] = prev + line
                        continue
                    }
                }
            }
            out.add(line)
        }
        return out
    }

    private fun splitCells(text: String): List<String> =
        text.split(CELL_SEP)
            .map { it.trim().trim(*SEPARATORS).trim('"', '\'', '“', '”', '‘', '’').trim() }
            .filter { it.isNotEmpty() }

    // markdown 链接、img 标签、行首的 # - * 1. 这类符号，先整理成「名字：网址」
    private fun normalize(raw: String): String {
        var t = raw.trim()
        if (t.isEmpty()) return t
        t = HTML_IMG.replace(t) { m ->
            val alt = HTML_ALT.find(m.value)?.groupValues?.get(1).orEmpty()
            alt + "：" + m.groupValues[1]
        }
        t = MD_LINK.replace(t) { m -> m.groupValues[1] + "：" + m.groupValues[2] }
        t = LEADING.replace(t, "")
        return t.trim()
    }

    private fun entriesOfNormalized(t: String, group: String): List<Entry> {
        val spans = findUrls(t)
        if (spans.isEmpty()) return emptyList()
        val out = ArrayList<Entry>()
        var start = 0
        for (span in spans) {
            // 每个网址前面、上一个网址后面的那段字就是它的名字（逗号、竖线、制表符隔开的后面几段当画面内容）
            var parts = splitCells(t.substring(start, span.start))
            // 整行只有一个网址、前面没字，名字写在网址后面
            if (parts.isEmpty() && spans.size == 1) parts = splitCells(t.substring(span.end))
            val name = StickerNames.clean(parts.firstOrNull().orEmpty())
            val desc = StickerNames.cleanDescription(parts.drop(1).joinToString("，"))
            out.add(Entry(name, desc, group, span.url, null, span.url))
            start = span.end
        }
        return out
    }

    fun entriesOfLine(raw: String, group: String): List<Entry> = entriesOfNormalized(normalize(raw), group)

    private fun isHeading(t: String): Boolean {
        if (t.length > 40) return false
        if (WARNINGS.any { t.contains(it) }) return false
        return t.any { it.isLetterOrDigit() }
    }

    private class Piece(val text: String, val images: List<ByteArray>)

    private class Collector(fallbackTitle: String) {
        val entries = ArrayList<Entry>()
        var group: String = fallbackTitle

        fun line(raw: String) {
            val t = normalize(raw)
            if (t.isEmpty()) return
            val found = entriesOfNormalized(t, group)
            if (found.isNotEmpty()) {
                entries.addAll(found)
                return
            }
            if (isHeading(t)) {
                val g = StickerNames.cleanGroup(t)
                if (g.isNotEmpty()) group = g
            }
        }

        fun lines(raw: List<String>) {
            joinBrokenUrls(raw.map { it.trim() }.filter { it.isNotEmpty() }).forEach { line(it) }
        }

        fun image(bytes: ByteArray, name: String, description: String) {
            entries.add(
                Entry(
                    StickerNames.clean(name),
                    StickerNames.cleanDescription(description),
                    group,
                    null,
                    bytes,
                    "sha1:" + sha1(bytes),
                ),
            )
        }

        // 一整行的格子：有网址的格子配没网址的格子，第一格没网址的当名字，其余当画面内容
        fun row(cells: List<String>) {
            val cs = cells.map { normalize(it) }.filter { it.isNotEmpty() }
            if (cs.isEmpty()) return
            val withUrl = cs.filter { findUrls(it).isNotEmpty() }
            val plain = cs.filter { findUrls(it).isEmpty() }
            if (withUrl.isEmpty()) {
                if (cs.size == 1) line(cs[0])
                return
            }
            if (plain.isEmpty()) {
                cs.forEach { line(it) }
                return
            }
            val name = StickerNames.clean(plain[0].trim(*SEPARATORS))
            val desc = StickerNames.cleanDescription(plain.drop(1).joinToString("，"))
            var first = true
            for (cell in withUrl) {
                for (span in findUrls(cell)) {
                    entries.add(
                        Entry(
                            if (first) name else "",
                            if (first) desc else "",
                            group,
                            span.url,
                            null,
                            span.url,
                        ),
                    )
                    first = false
                }
            }
        }

        fun paragraph(piece: Piece) {
            val lines = joinBrokenUrls(piece.text.split('\n').map { it.trim() }.filter { it.isNotEmpty() })
            if (piece.images.isEmpty()) {
                lines.forEach { line(it) }
                return
            }
            val plain = ArrayList<String>()
            for (l in lines) {
                if (findUrls(normalize(l)).isEmpty()) plain.add(l) else line(l)
            }
            val hint = plain.joinToString(" ").trim()
            val name = if (hint.length <= 30 && WARNINGS.none { hint.contains(it) }) hint else ""
            piece.images.forEach { image(it, name, "") }
        }

        fun rowPieces(cells: List<Piece>) {
            val images = cells.flatMap { it.images }
            val texts = cells.map { it.text.replace('\n', ' ').trim() }.filter { it.isNotEmpty() }
            if (images.isEmpty()) {
                row(texts)
                return
            }
            val plain = texts.filter { findUrls(normalize(it)).isEmpty() }
            val name = plain.firstOrNull().orEmpty()
            val desc = plain.drop(1).joinToString("，")
            images.forEachIndexed { i, b -> image(b, if (i == 0) name else "", if (i == 0) desc else "") }
            texts.filter { it !in plain }.forEach { line(it) }
        }
    }

    // ---------- 纯文字 ----------

    private fun parseText(input: InputStream, fallbackTitle: String): Parsed? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > MAX_TEXT) break
            out.write(buffer, 0, n)
        }
        return parseTextLines(decodeText(out.toByteArray()), fallbackTitle)
    }

    // 单独拿出来，不依赖安卓，方便写测试
    fun parseTextLines(text: String, fallbackTitle: String): Parsed? {
        val collector = Collector(fallbackTitle)
        collector.lines(text.split('\n'))
        if (collector.entries.isEmpty()) return null
        return Parsed(fallbackTitle, collector.entries)
    }

    // 先按 UTF-8 读，读不通就按中文常见的 GBK 读；带 BOM 的 UTF-16 也认
    private fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        val offset = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, offset, bytes.size - offset))
                .toString()
        } catch (e: CharacterCodingException) {
            String(bytes, offset, bytes.size - offset, Charset.forName("GBK"))
        }
    }

    // =====================================================================
    // docx
    // =====================================================================

    private fun parseDocx(input: InputStream, fallbackTitle: String): Parsed? {
        var xml: String? = null
        var rels: String? = null
        val media = HashMap<String, ByteArray>()
        var mediaTotal = 0L
        ZipInputStream(input.buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                if (!entry.isDirectory) {
                    when {
                        name == "word/document.xml" -> xml = zip.readBytes().toString(Charsets.UTF_8)
                        name == "word/_rels/document.xml.rels" -> rels = zip.readBytes().toString(Charsets.UTF_8)
                        name.startsWith("word/media/") -> {
                            val bytes = zip.readBytes()
                            if (bytes.size <= MAX_IMAGE && mediaTotal + bytes.size <= MAX_MEDIA_TOTAL) {
                                media[name.removePrefix("word/")] = bytes
                                mediaTotal += bytes.size
                            }
                        }
                    }
                }
                entry = zip.nextEntry
            }
        }
        val text = xml ?: return null
        return parseDocxXml(text, fallbackTitle, rels, media)
    }

    // 表格的一行 / 空段落 / 普通段落，按出现的顺序一块一块拿
    private val DOC_BLOCK = Regex("<w:tr\\b.*?</w:tr>|<w:p\\b[^>]*/>|<w:p\\b.*?</w:p>", RegexOption.DOT_MATCHES_ALL)
    private val CELL_BLOCK = Regex("<w:tc\\b.*?</w:tc>", RegexOption.DOT_MATCHES_ALL)

    // 依次：文字、域代码、域的开始/分隔/结束、链接开头、链接结尾、换行或制表或段落结尾、图片
    private val DOC_TOKEN = Regex(
        "<w:t(?:\\s[^>]*)?>(.*?)</w:t>" +
            "|<w:instrText[^>]*>(.*?)</w:instrText>" +
            "|<w:fldChar\\b[^>]*?w:fldCharType=\"(\\w+)\"[^>]*>" +
            "|(<w:hyperlink\\b[^>]*>)" +
            "|(</w:hyperlink>)" +
            "|(<w:br\\b[^>]*>|<w:tab\\b[^>]*>|</w:p>)" +
            "|(<a:blip\\b[^>]*>|<v:imagedata\\b[^>]*>)",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val FIELD_LINK = Regex("HYPERLINK\\s+\"([^\"]+)\"", RegexOption.IGNORE_CASE)
    private val REL_TAG = Regex("<Relationship\\b[^>]*>")
    private val ATTR_ID = Regex("\\bId=\"([^\"]*)\"")
    private val ATTR_TARGET = Regex("\\bTarget=\"([^\"]*)\"")
    private val ATTR_LINK_ID = Regex("r:id=\"([^\"]+)\"")
    private val ATTR_IMAGE_ID = Regex("r:(?:embed|id)=\"([^\"]+)\"")

    private fun parseRels(xml: String?): Map<String, String> {
        if (xml == null) return emptyMap()
        val map = HashMap<String, String>()
        for (m in REL_TAG.findAll(xml)) {
            val id = ATTR_ID.find(m.value)?.groupValues?.get(1) ?: continue
            val target = ATTR_TARGET.find(m.value)?.groupValues?.get(1) ?: continue
            map[id] = unescape(target)
        }
        return map
    }

    private fun scan(xml: String, rels: Map<String, String>, media: Map<String, ByteArray>): Piece {
        val sb = StringBuilder()
        val images = ArrayList<ByteArray>()
        var fieldUrl: String? = null
        var fieldStart = -1
        var linkUrl: String? = null
        var linkStart = 0
        for (m in DOC_TOKEN.findAll(xml)) {
            val g = m.groups
            when {
                g[1] != null -> sb.append(unescape(g[1]!!.value))
                g[2] != null -> {
                    val target = FIELD_LINK.find(unescape(g[2]!!.value))?.groupValues?.get(1)?.trim()
                    if (target != null && target.startsWith("http", ignoreCase = true)) {
                        fieldUrl = target
                        fieldStart = -1
                    }
                }
                g[3] != null -> {
                    val kind = g[3]!!.value
                    if (kind == "separate" && fieldUrl != null) {
                        fieldStart = sb.length
                    } else if (kind == "end" && fieldUrl != null) {
                        val shown = if (fieldStart >= 0) sb.substring(fieldStart) else ""
                        // 显示出来的是名字、不是网址：把链接背后的网址补在名字后面
                        if (!shown.contains("http", ignoreCase = true)) sb.append('：').append(fieldUrl)
                        fieldUrl = null
                        fieldStart = -1
                    }
                }
                g[4] != null -> {
                    val id = ATTR_LINK_ID.find(g[4]!!.value)?.groupValues?.get(1)
                    val target = id?.let { rels[it] }
                    linkUrl = if (target != null && target.startsWith("http", ignoreCase = true)) target else null
                    linkStart = sb.length
                }
                g[5] != null -> {
                    val url = linkUrl
                    if (url != null) {
                        val shown = sb.substring(linkStart)
                        if (!shown.contains("http", ignoreCase = true)) sb.append('：').append(url)
                    }
                    linkUrl = null
                }
                g[6] != null -> sb.append('\n')
                g[7] != null -> {
                    val id = ATTR_IMAGE_ID.find(g[7]!!.value)?.groupValues?.get(1)
                    val path = id?.let { rels[it] }?.removePrefix("/")?.removePrefix("word/")
                    val bytes = path?.let { media[it] }
                    if (bytes != null) images.add(bytes)
                }
            }
        }
        return Piece(sb.toString(), images)
    }

    // 单独拿出来，不依赖安卓，方便写测试
    fun parseDocxXml(
        xml: String,
        fallbackTitle: String,
        relsXml: String? = null,
        media: Map<String, ByteArray> = emptyMap(),
    ): Parsed? {
        val rels = parseRels(relsXml)
        val collector = Collector(fallbackTitle)
        for (block in DOC_BLOCK.findAll(xml)) {
            val value = block.value
            if (value.startsWith("<w:tr")) {
                val cells = CELL_BLOCK.findAll(value).map { scan(it.value, rels, media) }.toList()
                collector.rowPieces(cells)
            } else {
                collector.paragraph(scan(value, rels, media))
            }
        }
        if (collector.entries.isEmpty()) return null
        return Parsed(fallbackTitle, collector.entries)
    }

    private fun unescape(s: String): String = s
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")

    // =====================================================================
    // json
    // =====================================================================

    private val NAME_KEYS = listOf("name", "title", "label", "text", "alias", "word", "key")
    private val DESCRIPTION_KEYS = listOf("description", "desc", "meaning", "caption", "alt", "remark", "note", "intro", "tags", "tag")
    private val SOURCE_KEYS = listOf(
        "url", "imageData", "originalUrl", "src", "image", "imageUrl", "image_url", "img", "pic", "picture",
        "link", "data", "base64", "file", "path", "content",
    )
    private val GROUP_KEYS = listOf("name", "title", "groupName", "packName", "albumName")
    private val SKIP_KEYS = setOf("libraryItems")

    fun parseJson(input: InputStream, fallbackTitle: String): Parsed? {
        val reader = JsonReader(InputStreamReader(skipBom(input), Charsets.UTF_8))
        reader.isLenient = true
        val tree = try {
            readTree(reader, 0)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { reader.close() }
        }
        val walker = JsonWalker()
        walker.walk(tree, "")
        if (walker.out.isEmpty()) return null
        val title = walker.firstGroup.ifEmpty { fallbackTitle }
        return Parsed(title, walker.out.map { if (it.group.isEmpty()) it.inGroup(title) else it })
    }

    private fun skipBom(input: InputStream): InputStream {
        val pushback = PushbackInputStream(input.buffered(), 3)
        val head = ByteArray(3)
        val read = pushback.read(head)
        val bom = read == 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() && head[2] == 0xBF.toByte()
        if (!bom && read > 0) pushback.unread(head, 0, read)
        return pushback
    }

    // 整份读成「字典 / 列表 / 字符串」，文件中途断掉时把已经读到的部分留下
    private fun readTree(r: JsonReader, depth: Int): Any? {
        return when (r.peek()) {
            JsonToken.BEGIN_OBJECT -> {
                val map = LinkedHashMap<String, Any?>()
                try {
                    r.beginObject()
                    while (r.hasNext()) {
                        val key = r.nextName()
                        if (depth >= MAX_DEPTH) r.skipValue() else map[key] = readTree(r, depth + 1)
                    }
                    r.endObject()
                } catch (e: Exception) {
                    // 读到这里断了，留下前面读到的
                }
                map
            }
            JsonToken.BEGIN_ARRAY -> {
                val list = ArrayList<Any?>()
                try {
                    r.beginArray()
                    while (r.hasNext()) {
                        if (depth >= MAX_DEPTH) r.skipValue() else list.add(readTree(r, depth + 1))
                    }
                    r.endArray()
                } catch (e: Exception) {
                    // 读到这里断了，留下前面读到的
                }
                list
            }
            JsonToken.STRING, JsonToken.NUMBER -> r.nextString()
            JsonToken.BOOLEAN -> r.nextBoolean().toString()
            JsonToken.NULL -> {
                r.nextNull()
                null
            }
            else -> {
                r.skipValue()
                null
            }
        }
    }

    private fun isSource(s: String): Boolean {
        val t = s.trimStart()
        return t.startsWith("data:") || t.startsWith("http://") || t.startsWith("https://")
    }

    private class JsonWalker {
        val out = ArrayList<Entry>()
        var firstGroup = ""

        fun walk(node: Any?, group: String) {
            when (node) {
                is List<*> -> for (item in node) walkItem(item, group)
                is Map<*, *> -> walkMap(node, group)
            }
        }

        private fun walkItem(item: Any?, group: String) {
            when (item) {
                is Map<*, *> -> walkMap(item, group)
                is List<*> -> walk(item, group)
                is String -> out.addAll(entriesOfLine(item, group))
            }
        }

        private fun walkMap(map: Map<*, *>, group: String) {
            val source = pickSource(map)
            if (source != null) {
                val entry = toEntry(pickText(map, NAME_KEYS), pickDescription(map), source)
                if (entry != null) out.add(entry.inGroup(group))
                return
            }
            val own = ownGroupName(map)
            if (own.isNotEmpty() && firstGroup.isEmpty()) firstGroup = own
            val g = own.ifEmpty { group }
            for ((k, v) in map) {
                val key = k as? String ?: continue
                when (v) {
                    is List<*>, is Map<*, *> -> if (key !in SKIP_KEYS) walk(v, g)
                    // 「名字: 网址」这种字典
                    is String -> if (isSource(v)) toEntry(key, "", v)?.let { out.add(it.inGroup(g)) }
                }
            }
        }

        private fun pickSource(map: Map<*, *>): String? {
            for (key in SOURCE_KEYS) {
                val v = (map[key] as? String)?.trim() ?: continue
                if (isSource(v)) return v
            }
            return null
        }

        private fun pickText(map: Map<*, *>, keys: List<String>): String {
            for (key in keys) {
                val v = (map[key] as? String)?.trim().orEmpty()
                if (v.isNotEmpty()) return v
            }
            return ""
        }

        private fun pickDescription(map: Map<*, *>): String {
            for (key in DESCRIPTION_KEYS) {
                when (val v = map[key]) {
                    is String -> if (v.isNotBlank()) return v
                    is List<*> -> {
                        val joined = v.filterIsInstance<String>().filter { it.isNotBlank() }.joinToString("，")
                        if (joined.isNotEmpty()) return joined
                    }
                }
            }
            return ""
        }

        // 这一层自己的包名：有 library.name 用它；否则这一层带名字、下面又挂着列表，名字就是包名
        private fun ownGroupName(map: Map<*, *>): String {
            val lib = map["library"] as? Map<*, *>
            val libName = (lib?.get("name") as? String).orEmpty()
            if (libName.isNotBlank()) return StickerNames.cleanGroup(libName)
            if (map.values.none { it is List<*> }) return ""
            return StickerNames.cleanGroup(pickText(map, GROUP_KEYS))
        }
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
                try {
                    Base64.decode(payload, Base64.URL_SAFE)
                } catch (e2: IllegalArgumentException) {
                    return null
                }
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
