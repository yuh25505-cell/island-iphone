package com.island.phone.data.worldbook

import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.room.withTransaction
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.worldbook.WorldbookCategoryEntity
import com.island.phone.data.db.worldbook.WorldbookEntity
import com.island.phone.data.db.worldbook.WorldbookEntryEntity
import com.island.phone.data.db.worldbook.WorldbookIdList
import com.island.phone.data.db.worldbook.WorldbookKeywords
import com.island.phone.data.db.worldbook.WorldbookScope
import com.island.phone.data.db.worldbook.WorldbookTrigger
import com.island.phone.data.db.preset.PresetLimits
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter

// 导入结果：导进来几本书、几个条目，以及文件里写了、但这里找不到的角色名（对应的条目已改成停用）
data class WorldbookImportResult(
    val books: Int,
    val entries: Int,
    val unmatchedRoles: List<String>,
)

// 世界书的导出和导入，用岛屿机自己的格式：一个 JSON 文件，带书、分类、条目，绑定的角色写名字不写编号。
// 导出只带世界书本身，不带挂载。导入边读边存，不设大小上限；整批在同一个事务里，失败或取消一条都不留
class WorldbookTransfer(
    private val db: IslandDatabase,
    private val repo: WorldbookRepository,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val dao get() = db.worldbookDao()

    suspend fun export(bookIds: List<Long>, out: OutputStream) {
        val names = db.characterDao().all().associate { it.id to it.name }
        val w = JsonWriter(OutputStreamWriter(out, Charsets.UTF_8))
        w.beginObject()
        w.name("format").value(FORMAT)
        w.name("version").value(1L)
        w.name("books").beginArray()
        for (id in bookIds) {
            val book = repo.book(id) ?: continue
            val cats = repo.categories(id)
            val catName = cats.associate { it.id to it.name }
            w.beginObject()
            w.name("name").value(book.name)
            w.name("enabled").value(book.enabled)
            w.name("categories").beginArray()
            cats.forEach { w.value(it.name) }
            w.endArray()
            w.name("entries").beginArray()
            var offset = 0
            while (true) {
                val page = repo.entriesPage(id, offset, 500)
                if (page.isEmpty()) break
                page.forEach { writeEntry(w, it, catName, names) }
                offset += page.size
            }
            w.endArray()
            w.endObject()
        }
        w.endArray()
        w.endObject()
        w.flush()
    }

    private fun writeEntry(w: JsonWriter, e: WorldbookEntryEntity, catName: Map<Long, String>, names: Map<Long, String>) {
        w.beginObject()
        w.name("title").value(e.title)
        w.name("body").value(e.body)
        w.name("enabled").value(e.enabled)
        val cat = e.categoryId?.let { catName[it] }
        if (cat != null) w.name("category").value(cat)
        w.name("scope").value(
            when (e.scope) {
                WorldbookScope.CHARACTER -> "character"
                WorldbookScope.GROUP -> "group"
                else -> "global"
            },
        )
        if (e.scope == WorldbookScope.CHARACTER) {
            w.name("roles").beginArray()
            WorldbookIdList.parse(e.bindIds).mapNotNull { names[it] }.forEach { w.value(it) }
            w.endArray()
        }
        w.name("trigger").value(if (e.triggerMode == WorldbookTrigger.KEYWORD) "keyword" else "always")
        w.name("keywords").beginArray()
        WorldbookKeywords.parse(e.keywords).forEach { w.value(it) }
        w.endArray()
        w.endObject()
    }

    // totalBytes 小于等于 0 表示不知道文件多大，不报进度。onProgress 给 0 到 100
    suspend fun import(input: InputStream, totalBytes: Long, onProgress: (Int) -> Unit): WorldbookImportResult {
        val counting = CountingInputStream(input)
        val reader = JsonReader(InputStreamReader(counting, Charsets.UTF_8))
        val roleIds = db.characterDao().all().associate { it.name to it.id }
        val unmatched = LinkedHashSet<String>()
        var books = 0
        var entries = 0
        val tick: () -> Unit = {
            if (totalBytes > 0) onProgress(((counting.count * 100) / totalBytes).toInt().coerceIn(0, 100))
        }
        db.withTransaction {
            var formatOk = false
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "format" -> formatOk = reader.nextString() == FORMAT
                    "books" -> {
                        if (!formatOk) throw IllegalArgumentException("format")
                        reader.beginArray()
                        while (reader.hasNext()) {
                            entries += readBook(reader, roleIds, unmatched, tick)
                            books++
                        }
                        reader.endArray()
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            if (!formatOk) throw IllegalArgumentException("format")
        }
        onProgress(100)
        return WorldbookImportResult(books, entries, unmatched.toList())
    }

    private suspend fun readBook(
        r: JsonReader,
        roleIds: Map<String, Long>,
        unmatched: MutableSet<String>,
        tick: () -> Unit,
    ): Int {
        val now = clock()
        var bookId = 0L
        var count = 0
        var name = ""
        var enabled = true
        var sort = 0L
        val cats = HashMap<String, Long>()

        suspend fun ensureBook(): Long {
            if (bookId == 0L) {
                bookId = dao.insertBook(
                    WorldbookEntity(
                        name = name.trim().ifEmpty { "导入的世界书" },
                        enabled = enabled,
                        createdAt = now,
                        updatedAt = now,
                    ),
                )
            }
            return bookId
        }

        suspend fun categoryId(catName: String?): Long? {
            if (catName.isNullOrBlank()) return null
            cats[catName]?.let { return it }
            val id = dao.appendCategory(WorldbookCategoryEntity(worldbookId = ensureBook(), name = catName, sortOrder = 0))
            cats[catName] = id
            return id
        }

        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "name" -> name = stringOrNull(r).orEmpty()
                "enabled" -> enabled = if (r.peek() == JsonToken.BOOLEAN) r.nextBoolean() else { r.skipValue(); true }
                "categories" -> {
                    r.beginArray()
                    while (r.hasNext()) categoryId(stringOrNull(r))
                    r.endArray()
                }
                "entries" -> {
                    r.beginArray()
                    while (r.hasNext()) {
                        if (count % 100 == 0) {
                            currentCoroutineContext().ensureActive()
                            tick()
                        }
                        val bid = ensureBook()
                        sort += PresetLimits.SORT_GAP
                        readEntry(r, bid, sort, roleIds, unmatched, ::categoryId)
                        count++
                    }
                    r.endArray()
                }
                else -> r.skipValue()
            }
        }
        r.endObject()
        ensureBook()
        return count
    }

    private suspend fun readEntry(
        r: JsonReader,
        bookId: Long,
        sort: Long,
        roleIds: Map<String, Long>,
        unmatched: MutableSet<String>,
        categoryOf: suspend (String?) -> Long?,
    ) {
        var title = ""
        var body = ""
        var enabled = true
        var category: String? = null
        var scopeText = "global"
        var triggerText = "always"
        val roles = ArrayList<String>()
        val keywords = ArrayList<String>()
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "title" -> title = stringOrNull(r).orEmpty()
                "body" -> body = stringOrNull(r).orEmpty()
                "enabled" -> enabled = if (r.peek() == JsonToken.BOOLEAN) r.nextBoolean() else { r.skipValue(); true }
                "category" -> category = stringOrNull(r)
                "scope" -> scopeText = stringOrNull(r).orEmpty()
                "trigger" -> triggerText = stringOrNull(r).orEmpty()
                "roles" -> stringList(r, roles)
                "keywords" -> stringList(r, keywords)
                else -> r.skipValue()
            }
        }
        r.endObject()
        val scope = when (scopeText) {
            "character" -> WorldbookScope.CHARACTER
            "group" -> WorldbookScope.GROUP
            else -> WorldbookScope.GLOBAL
        }
        val bind = ArrayList<Long>()
        if (scope == WorldbookScope.CHARACTER) {
            roles.forEach { role ->
                val id = roleIds[role]
                if (id != null) bind.add(id) else unmatched.add(role)
            }
        }
        val trigger = if (triggerText == "keyword") WorldbookTrigger.KEYWORD else WorldbookTrigger.ALWAYS
        val now = clock()
        dao.insertEntry(
            WorldbookEntryEntity(
                worldbookId = bookId,
                categoryId = categoryOf(category),
                title = title.ifBlank { "未命名" },
                body = body,
                enabled = enabled && (scope == WorldbookScope.GLOBAL || bind.isNotEmpty()),
                sortOrder = sort,
                scope = scope,
                bindIds = WorldbookIdList.format(bind),
                triggerMode = trigger,
                keywords = WorldbookKeywords.format(keywords),
                createdAt = now,
                updatedAt = now,
            ),
        )
    }

    private fun stringOrNull(r: JsonReader): String? =
        if (r.peek() == JsonToken.NULL) {
            r.nextNull()
            null
        } else {
            r.nextString()
        }

    private fun stringList(r: JsonReader, into: MutableList<String>) {
        if (r.peek() != JsonToken.BEGIN_ARRAY) {
            r.skipValue()
            return
        }
        r.beginArray()
        while (r.hasNext()) stringOrNull(r)?.let { into.add(it) }
        r.endArray()
    }

    private class CountingInputStream(source: InputStream) : FilterInputStream(source) {
        var count = 0L
            private set

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) count++
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) count += n
            return n
        }
    }

    companion object {
        const val FORMAT = "island-worldbook"
    }
}
