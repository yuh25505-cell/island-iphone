package com.island.phone.data.worldbook

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.room.withTransaction
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.PresetLimits
import com.island.phone.data.db.worldbook.WorldbookCategoryEntity
import com.island.phone.data.db.worldbook.WorldbookDao
import com.island.phone.data.db.worldbook.WorldbookEntity
import com.island.phone.data.db.worldbook.WorldbookEntryEntity
import com.island.phone.data.db.worldbook.WorldbookIdList
import com.island.phone.data.db.worldbook.WorldbookKeywords
import com.island.phone.data.db.worldbook.WorldbookScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import kotlin.coroutines.cancellation.CancellationException

// 导入结果：导进来几条，几条因为对不上角色被停用，对不上的名字有哪些
data class WorldbookImportResult(
    val bookId: Long,
    val bookName: String,
    val entryCount: Int,
    val categoryCount: Int,
    val disabledCount: Int,
    val unmatched: List<String>,
)

// 世界书的导入导出（岛屿机自己的格式，一个 JSON 文件）。
// 文件里绑定的角色用名字，不用编号；导入时按名字对应角色，对不上的条目改成停用。只带世界书本身，不带挂载。
// 导出一页一页读、边读边写；导入边读边存，整本书在同一个事务里，取消或失败时一条都不留，文件大小不设上限
class WorldbookTransfer(private val db: IslandDatabase) {

    suspend fun export(bookId: Long, out: OutputStream): Boolean = withContext(Dispatchers.IO) {
        val dao = db.worldbookDao()
        val book = dao.bookById(bookId) ?: return@withContext false
        val categories = dao.categoriesOf(bookId)
        val categoryName = categories.associate { it.id to it.name }
        val roleName = db.characterDao().all().associate { it.id to it.name }
        val writer = JsonWriter(OutputStreamWriter(out, Charsets.UTF_8))
        writer.beginObject()
        writer.name("format").value(FORMAT)
        writer.name("version").value(VERSION.toLong())
        writer.name("book").beginObject()
        writer.name("name").value(book.name)
        writer.name("enabled").value(book.enabled)
        writer.name("categories").beginArray()
        categories.forEach { category ->
            writer.beginObject()
            writer.name("name").value(category.name)
            writer.endObject()
        }
        writer.endArray()
        writer.name("entries").beginArray()
        var offset = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = dao.entriesPage(bookId, EXPORT_PAGE, offset)
            if (page.isEmpty()) break
            page.forEach { writeEntry(writer, it, categoryName, roleName) }
            offset += page.size
        }
        writer.endArray()
        writer.endObject()
        writer.endObject()
        writer.flush()
        true
    }

    private fun writeEntry(
        writer: JsonWriter,
        entry: WorldbookEntryEntity,
        categoryName: Map<Long, String>,
        roleName: Map<Long, String>,
    ) {
        writer.beginObject()
        writer.name("title").value(entry.title)
        writer.name("body").value(entry.body)
        writer.name("enabled").value(entry.enabled)
        val category = entry.categoryId?.let { categoryName[it] }
        if (category != null) writer.name("category").value(category)
        writer.name("scope").value(entry.scope.toLong())
        if (entry.scope == WorldbookScope.CHARACTER) {
            writer.name("bindNames").beginArray()
            WorldbookIdList.parse(entry.bindIds).mapNotNull { roleName[it] }.forEach { writer.value(it) }
            writer.endArray()
        }
        writer.name("trigger").value(entry.triggerMode.toLong())
        writer.name("keywords").beginArray()
        WorldbookKeywords.parse(entry.keywords).forEach { writer.value(it) }
        writer.endArray()
        writer.endObject()
    }

    // 导入。不是岛屿机的世界书文件、读到一半出错，都返回空，并且什么都不留；取消会把取消继续往外抛
    suspend fun import(input: InputStream, fallbackName: String, onBytes: (Long) -> Unit): WorldbookImportResult? =
        withContext(Dispatchers.IO) {
            val reader = JsonReader(InputStreamReader(CountingInputStream(input, onBytes), Charsets.UTF_8))
            val roleByName = db.characterDao().all().associate { it.name to it.id }
            try {
                db.withTransaction { readFile(reader, roleByName, fallbackName) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } finally {
                runCatching { reader.close() }
            }
        }

    private class ImportState(val dao: WorldbookDao, val fallbackName: String, val now: Long) {
        var bookId = 0L
        var bookName = ""
        var bookEnabled = true
        val categoryIds = HashMap<String, Long>()
        private var categorySort = 0L
        private val entrySort = HashMap<Long, Long>()
        var entryCount = 0
        var disabled = 0
        val unmatched = LinkedHashSet<String>()

        suspend fun ensureBook() {
            if (bookId != 0L) return
            val name = bookName.trim().ifEmpty { fallbackName }
            bookName = name
            bookId = dao.insertBook(WorldbookEntity(name = name, enabled = bookEnabled, createdAt = now, updatedAt = now))
        }

        suspend fun categoryId(name: String): Long? {
            val key = name.trim()
            if (key.isEmpty()) return null
            ensureBook()
            val old = categoryIds[key]
            if (old != null) return old
            categorySort += PresetLimits.SORT_GAP
            val id = dao.insertCategory(
                WorldbookCategoryEntity(worldbookId = bookId, name = key, sortOrder = categorySort),
            )
            categoryIds[key] = id
            return id
        }

        fun nextSort(categoryId: Long?): Long {
            val key = categoryId ?: -1L
            val next = (entrySort[key] ?: 0L) + PresetLimits.SORT_GAP
            entrySort[key] = next
            return next
        }
    }

    private suspend fun readFile(
        reader: JsonReader,
        roleByName: Map<String, Long>,
        fallbackName: String,
    ): WorldbookImportResult {
        val state = ImportState(db.worldbookDao(), fallbackName, System.currentTimeMillis())
        var recognized = false
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "format" -> recognized = readString(reader) == FORMAT
                "book" -> {
                    check(recognized)
                    readBook(reader, state, roleByName)
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        check(state.bookId != 0L)
        return WorldbookImportResult(
            bookId = state.bookId,
            bookName = state.bookName,
            entryCount = state.entryCount,
            categoryCount = state.categoryIds.size,
            disabledCount = state.disabled,
            unmatched = state.unmatched.toList(),
        )
    }

    private suspend fun readBook(reader: JsonReader, state: ImportState, roleByName: Map<String, Long>) {
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "name" -> state.bookName = readString(reader) ?: ""
                "enabled" -> state.bookEnabled = readBoolean(reader, true)
                "categories" -> readCategories(reader, state)
                "entries" -> readEntries(reader, state, roleByName)
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        state.ensureBook()
    }

    private suspend fun readCategories(reader: JsonReader, state: ImportState) {
        if (reader.peek() != JsonToken.BEGIN_ARRAY) {
            reader.skipValue()
            return
        }
        reader.beginArray()
        while (reader.hasNext()) {
            when (reader.peek()) {
                JsonToken.STRING -> {
                    state.categoryId(reader.nextString())
                }
                JsonToken.BEGIN_OBJECT -> {
                    reader.beginObject()
                    var name = ""
                    while (reader.hasNext()) {
                        if (reader.nextName() == "name") name = readString(reader) ?: "" else reader.skipValue()
                    }
                    reader.endObject()
                    state.categoryId(name)
                }
                else -> reader.skipValue()
            }
        }
        reader.endArray()
    }

    private suspend fun readEntries(reader: JsonReader, state: ImportState, roleByName: Map<String, Long>) {
        if (reader.peek() != JsonToken.BEGIN_ARRAY) {
            reader.skipValue()
            return
        }
        state.ensureBook()
        reader.beginArray()
        var count = 0
        while (reader.hasNext()) {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                reader.skipValue()
                continue
            }
            readEntry(reader, state, roleByName)
            count++
            if (count % 100 == 0) currentCoroutineContext().ensureActive()
        }
        reader.endArray()
    }

    private suspend fun readEntry(reader: JsonReader, state: ImportState, roleByName: Map<String, Long>) {
        var title = ""
        var body = ""
        var enabled = true
        var category: String? = null
        var scope = 0
        var bindNames: List<String> = emptyList()
        var trigger = 0
        var keywords: List<String> = emptyList()
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "title" -> title = readString(reader) ?: ""
                "body" -> body = readString(reader) ?: ""
                "enabled" -> enabled = readBoolean(reader, true)
                "category" -> category = readString(reader)
                "scope" -> scope = readInt(reader, 0)
                "bindNames" -> bindNames = readStrings(reader)
                "trigger" -> trigger = readInt(reader, 0)
                "keywords" -> keywords = readStrings(reader)
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        val categoryId = category?.let { state.categoryId(it) }
        val finalScope = when (scope) {
            WorldbookScope.CHARACTER -> WorldbookScope.CHARACTER
            WorldbookScope.GROUP -> WorldbookScope.GROUP
            else -> WorldbookScope.GLOBAL
        }
        var bind: List<Long> = emptyList()
        var finalEnabled = enabled
        if (finalScope == WorldbookScope.CHARACTER) {
            bind = bindNames.mapNotNull { roleByName[it] }.distinct()
            bindNames.filter { it !in roleByName }.forEach { state.unmatched.add(it) }
            if (bind.isEmpty()) {
                finalEnabled = false
                state.disabled++
            }
        } else if (finalScope == WorldbookScope.GROUP) {
            bindNames.forEach { state.unmatched.add(it) }
            finalEnabled = false
            state.disabled++
        }
        state.dao.insertEntry(
            WorldbookEntryEntity(
                worldbookId = state.bookId,
                categoryId = categoryId,
                title = title.trim().ifEmpty { "未命名条目" },
                body = body,
                enabled = finalEnabled,
                sortOrder = state.nextSort(categoryId),
                scope = finalScope,
                bindIds = WorldbookIdList.format(bind),
                triggerMode = if (trigger == 1) 1 else 0,
                keywords = WorldbookKeywords.format(keywords),
                createdAt = state.now,
                updatedAt = state.now,
            ),
        )
        state.entryCount++
    }

    private fun readString(reader: JsonReader): String? = when (reader.peek()) {
        JsonToken.NULL -> {
            reader.nextNull()
            null
        }
        JsonToken.STRING, JsonToken.NUMBER -> reader.nextString()
        JsonToken.BOOLEAN -> reader.nextBoolean().toString()
        else -> {
            reader.skipValue()
            null
        }
    }

    private fun readBoolean(reader: JsonReader, default: Boolean): Boolean = when (reader.peek()) {
        JsonToken.BOOLEAN -> reader.nextBoolean()
        JsonToken.NULL -> {
            reader.nextNull()
            default
        }
        else -> {
            reader.skipValue()
            default
        }
    }

    private fun readInt(reader: JsonReader, default: Int): Int = when (reader.peek()) {
        JsonToken.NUMBER, JsonToken.STRING -> reader.nextString().toDoubleOrNull()?.toInt() ?: default
        JsonToken.NULL -> {
            reader.nextNull()
            default
        }
        else -> {
            reader.skipValue()
            default
        }
    }

    private fun readStrings(reader: JsonReader): List<String> {
        if (reader.peek() != JsonToken.BEGIN_ARRAY) {
            reader.skipValue()
            return emptyList()
        }
        val out = ArrayList<String>()
        reader.beginArray()
        while (reader.hasNext()) {
            val text = readString(reader)
            if (text != null) out.add(text)
        }
        reader.endArray()
        return out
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
        const val FORMAT = "island-worldbook"
        const val VERSION = 1
        private const val EXPORT_PAGE = 200
    }
}
