package com.island.phone.data.worldbook

import android.util.JsonReader
import android.util.JsonWriter
import androidx.room.withTransaction
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.PresetLimits
import com.island.phone.data.db.worldbook.WorldbookDao
import com.island.phone.data.db.worldbook.WorldbookEntity
import com.island.phone.data.db.worldbook.WorldbookEntryEntity
import com.island.phone.data.db.worldbook.WorldbookIdList
import com.island.phone.data.db.worldbook.WorldbookKeywords
import com.island.phone.data.db.worldbook.WorldbookScope
import com.island.phone.data.db.worldbook.WorldbookTrigger
import com.island.phone.data.files.PersonaTextImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.util.zip.ZipInputStream
import kotlin.coroutines.cancellation.CancellationException

// 导进来的一本书：编号、名字、条目数
data class WorldbookImportedBook(
    val bookId: Long,
    val name: String,
    val entryCount: Int,
)

// 一次导入的结果。选 json 文件是一本书；选 zip 压缩包，里面每个 json 文件各是一本书，
// 压缩包里的 docx、txt 文件每个变成一个条目，合在一起放进一本以压缩包名字命名的书
data class WorldbookImportResult(
    val books: List<WorldbookImportedBook>,
) {
    val entryCount: Int get() = books.sumOf { it.entryCount }
}

// 世界书的导入导出，只用市面上通用的格式，不做岛屿机自己的格式。
// 导出：酒馆世界书的 json（别的软件也能读）；整本书有分类时，最外层多带一个 category，别的软件会忽略它，岛屿机导入时会认回来。
// 导入：json 文件（酒馆世界书、角色卡自带的世界书、条目数组），或者 zip 压缩包（里面可以有 json、docx、txt）；json 的读法见 WorldbookFileParser。
// 导入边读边存，所有的书在同一个事务里，取消或出错时一条都不留，文件大小不设上限
class WorldbookTransfer(private val db: IslandDatabase) {

    suspend fun export(bookId: Long, out: OutputStream): Boolean = withContext(Dispatchers.IO) {
        val dao = db.worldbookDao()
        val book = dao.bookById(bookId) ?: return@withContext false
        val writer = JsonWriter(OutputStreamWriter(out, Charsets.UTF_8))
        writer.beginObject()
        writer.name("name").value(book.name)
        if (book.category.isNotEmpty()) writer.name("category").value(book.category)
        writer.name("entries").beginObject()
        var offset = 0
        var index = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = dao.entriesPage(bookId, EXPORT_PAGE, offset)
            if (page.isEmpty()) break
            page.forEach { entry ->
                writer.name(index.toString())
                writeEntry(writer, entry, index)
                index++
            }
            offset += page.size
        }
        writer.endObject()
        writer.endObject()
        writer.flush()
        true
    }

    // 酒馆世界书里一个条目该有的字段；岛屿机里没有的概念（绑定角色）不带，条目也没有分类
    private fun writeEntry(writer: JsonWriter, entry: WorldbookEntryEntity, index: Long) {
        writer.beginObject()
        writer.name("uid").value(index)
        writer.name("key").beginArray()
        if (entry.triggerMode == WorldbookTrigger.KEYWORD) {
            WorldbookKeywords.parse(entry.keywords).forEach { writer.value(it) }
        }
        writer.endArray()
        writer.name("keysecondary").beginArray().endArray()
        writer.name("comment").value(entry.title)
        writer.name("content").value(entry.body)
        writer.name("constant").value(entry.triggerMode == WorldbookTrigger.ALWAYS)
        writer.name("vectorized").value(false)
        writer.name("selective").value(true)
        writer.name("selectiveLogic").value(0L)
        writer.name("addMemo").value(true)
        writer.name("order").value(100L)
        writer.name("position").value(0L)
        writer.name("disable").value(!entry.enabled)
        writer.name("excludeRecursion").value(false)
        writer.name("preventRecursion").value(false)
        writer.name("delayUntilRecursion").value(false)
        writer.name("probability").value(100L)
        writer.name("useProbability").value(true)
        writer.name("depth").value(4L)
        writer.name("group").value("")
        writer.name("groupOverride").value(false)
        writer.name("groupWeight").value(100L)
        writer.name("displayIndex").value(index)
        writer.endObject()
    }

    // 导入。不是 json 也不是 zip、读到一半出错、里面一本世界书都没有，都返回空，并且什么都不留；取消会把取消继续往外抛
    suspend fun import(input: InputStream, fallbackName: String, onBytes: (Long) -> Unit): WorldbookImportResult? =
        withContext(Dispatchers.IO) {
            val source = BufferedInputStream(CountingInputStream(input, onBytes))
            try {
                db.withTransaction { readAll(source, fallbackName) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }

    private suspend fun readAll(source: BufferedInputStream, fallbackName: String): WorldbookImportResult? {
        val books = ArrayList<WorldbookImportedBook>()
        if (isZip(source)) {
            // 压缩包里的 docx、txt 零散文件，都放进这一本书里
            val loose = DbSink(db.worldbookDao(), fallbackName, System.currentTimeMillis())
            val zip = ZipInputStream(source)
            var entry = zip.nextEntry
            while (entry != null) {
                currentCoroutineContext().ensureActive()
                val path = entry.name
                val fileName = path.substringAfterLast('/')
                val lower = fileName.lowercase()
                val usable = !entry.isDirectory && !path.startsWith("__MACOSX") && !fileName.startsWith(".")
                if (usable && lower.endsWith(".json")) {
                    val bookName = fileName.substring(0, fileName.length - ".json".length)
                    readJson(NoCloseInputStream(zip), bookName)?.let { books.add(it) }
                } else if (usable && (lower.endsWith(".docx") || lower.endsWith(".txt"))) {
                    val bytes = NoCloseInputStream(zip).readBytes()
                    val raw = if (lower.endsWith(".docx")) {
                        runCatching { PersonaTextImporter.extractDocx(ByteArrayInputStream(bytes)) }.getOrNull()
                    } else {
                        PersonaTextImporter.decodeText(bytes)
                    }
                    val text = PersonaTextImporter.tidy(raw.orEmpty())
                    if (text.isNotEmpty()) {
                        val title = fileName.substring(0, fileName.lastIndexOf('.'))
                        loose.addEntry(
                            ParsedWorldbookEntry(
                                title = title,
                                body = text,
                                keywords = emptyList(),
                                enabled = true,
                                constant = true,
                            ),
                        )
                    }
                }
                entry = zip.nextEntry
            }
            if (loose.bookId != 0L) books.add(WorldbookImportedBook(loose.bookId, loose.name, loose.count))
        } else {
            readJson(source, fallbackName)?.let { books.add(it) }
        }
        return if (books.isEmpty()) null else WorldbookImportResult(books)
    }

    // 压缩包的开头两个字节是 P K
    private fun isZip(source: BufferedInputStream): Boolean {
        source.mark(8)
        val first = source.read()
        val second = source.read()
        source.reset()
        return first == 0x50 && second == 0x4B
    }

    private suspend fun readJson(stream: InputStream, fallbackName: String): WorldbookImportedBook? {
        val buffered = BufferedInputStream(stream)
        buffered.mark(4)
        val b0 = buffered.read()
        val b1 = buffered.read()
        val b2 = buffered.read()
        val hasBom = b0 == 0xEF && b1 == 0xBB && b2 == 0xBF
        if (!hasBom) buffered.reset()
        val reader = JsonReader(InputStreamReader(buffered, Charsets.UTF_8))
        reader.isLenient = true
        val sink = DbSink(db.worldbookDao(), fallbackName, System.currentTimeMillis())
        WorldbookFileParser.parse(reader, sink)
        return if (sink.bookId == 0L) {
            null
        } else {
            WorldbookImportedBook(sink.bookId, sink.name, sink.count)
        }
    }

    // 读到一个条目就存一个；第一个条目来的时候才建书，所以里面没有条目的文件不会留下空书
    private class DbSink(
        private val dao: WorldbookDao,
        private val fallbackName: String,
        private val now: Long,
    ) : WorldbookSink {
        var bookId = 0L
            private set
        var name = ""
            private set
        var count = 0
            private set
        private var category = ""
        private var sort = 0L

        override suspend fun setName(name: String) {
            val clean = name.trim().take(NAME_MAX)
            if (clean.isEmpty()) return
            this.name = clean
            if (bookId != 0L) {
                dao.bookById(bookId)?.let { dao.updateBook(it.copy(name = clean)) }
            }
        }

        // 整本书的分类；书已经建好了（分类写在条目后面）就补上
        override suspend fun setCategory(category: String) {
            val clean = category.trim().take(CATEGORY_MAX)
            if (clean.isEmpty()) return
            this.category = clean
            if (bookId != 0L) {
                dao.bookById(bookId)?.let { dao.updateBook(it.copy(category = clean)) }
            }
        }

        override suspend fun addEntry(entry: ParsedWorldbookEntry) {
            if (bookId == 0L) {
                if (name.isEmpty()) name = fallbackName.trim().take(NAME_MAX).ifEmpty { "导入的世界书" }
                bookId = dao.insertBook(
                    WorldbookEntity(name = name, createdAt = now, updatedAt = now, category = category),
                )
            }
            sort += PresetLimits.SORT_GAP
            val keyword = !entry.constant && entry.keywords.isNotEmpty()
            dao.insertEntry(
                WorldbookEntryEntity(
                    worldbookId = bookId,
                    categoryId = null,
                    title = entry.title.ifEmpty { "未命名条目" }.take(TITLE_MAX),
                    body = entry.body,
                    enabled = entry.enabled,
                    sortOrder = sort,
                    scope = WorldbookScope.GLOBAL,
                    bindIds = WorldbookIdList.format(emptyList()),
                    triggerMode = if (keyword) WorldbookTrigger.KEYWORD else WorldbookTrigger.ALWAYS,
                    keywords = WorldbookKeywords.format(if (keyword) entry.keywords else emptyList()),
                    createdAt = now,
                    updatedAt = now,
                ),
            )
            count++
            if (count % 100 == 0) currentCoroutineContext().ensureActive()
        }
    }

    // 读压缩包里的一个文件时，读完不能把整个压缩包关掉
    private class NoCloseInputStream(input: InputStream) : FilterInputStream(input) {
        override fun close() {}
    }

    // 数着读了多少字节，用来显示导入进度
    private class CountingInputStream(input: InputStream, private val onBytes: (Long) -> Unit) : FilterInputStream(input) {
        private var total = 0L

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) add(1)
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) add(n)
            return n
        }

        private fun add(n: Int) {
            total += n
            onBytes(total)
        }
    }

    companion object {
        private const val EXPORT_PAGE = 200
        private const val NAME_MAX = 60
        private const val TITLE_MAX = 100
        private const val CATEGORY_MAX = 12
    }
}
