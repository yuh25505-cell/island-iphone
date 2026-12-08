package com.island.phone.data.worldbook

import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.worldbook.WorldbookCategoryEntity
import com.island.phone.data.db.worldbook.WorldbookEntity
import com.island.phone.data.db.worldbook.WorldbookEntryEntity
import com.island.phone.data.db.worldbook.WorldbookIdList
import com.island.phone.data.db.worldbook.WorldbookInject
import com.island.phone.data.db.worldbook.WorldbookKeywords
import com.island.phone.data.db.worldbook.WorldbookScope
import com.island.phone.data.db.worldbook.WorldbookTrigger

// 条目编辑弹窗填的内容。scope 见 WorldbookScope，triggerMode 见 WorldbookTrigger；
// 关键词一个一个放进列表里，存的时候会去掉空的和重复的。
// injectOrder 是注入数字，数字越大越先读，存的时候会限制在 0 到 9999 之间
data class WorldbookEntryDraft(
    val title: String,
    val body: String = "",
    val enabled: Boolean = true,
    val categoryId: Long? = null,
    val scope: Int = WorldbookScope.GLOBAL,
    val bindIds: List<Long> = emptyList(),
    val triggerMode: Int = WorldbookTrigger.ALWAYS,
    val keywords: List<String> = emptyList(),
    val injectOrder: Int = WorldbookInject.DEFAULT,
)

// 世界书的读写入口。只管存取，不拼提示词（读取接入在 P5-4）。
// 页面和别的功能不要直接碰世界书的表，都从这里走。
class WorldbookRepository(
    private val db: IslandDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val dao get() = db.worldbookDao()

    // ---------- 世界书 ----------

    // 名字不能为空；返回新世界书的编号
    suspend fun createBook(name: String): Long? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val now = clock()
        return dao.insertBook(WorldbookEntity(name = trimmed, createdAt = now, updatedAt = now))
    }

    suspend fun renameBook(id: Long, name: String): Boolean {
        val trimmed = name.trim()
        val old = dao.bookById(id)
        if (trimmed.isEmpty() || old == null) return false
        dao.updateBook(old.copy(name = trimmed, updatedAt = clock()))
        return true
    }

    suspend fun setBookEnabled(id: Long, enabled: Boolean): Boolean {
        val old = dao.bookById(id) ?: return false
        dao.updateBook(old.copy(enabled = enabled, updatedAt = clock()))
        return true
    }

    // 复制：分类和条目都复制，挂载不复制。新书叫「原名 副本」，重名往后加数字
    suspend fun copyBook(id: Long): Long? {
        val source = dao.bookById(id) ?: return null
        val taken = dao.allBooks().map { it.name }.toSet()
        var name = source.name + " 副本"
        var n = 2
        while (name in taken) {
            name = source.name + " 副本" + n
            n++
        }
        return dao.copyBook(id, name, clock())
    }

    // 删除：分类、条目、它在所有场景和角色下的挂载一起删
    suspend fun deleteBook(id: Long) = dao.deleteBook(id)

    suspend fun book(id: Long): WorldbookEntity? = dao.bookById(id)

    // 最近修改的在最前面
    suspend fun books(): List<WorldbookEntity> = dao.allBooks()

    suspend fun bookCount(): Int = dao.countBooks()

    // ---------- 分类 ----------

    suspend fun addCategory(bookId: Long, name: String): Long? {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || dao.bookById(bookId) == null) return null
        return dao.appendCategory(WorldbookCategoryEntity(worldbookId = bookId, name = trimmed, sortOrder = 0))
    }

    suspend fun renameCategory(id: Long, name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || dao.categoryById(id) == null) return false
        dao.renameCategory(id, trimmed)
        return true
    }

    // newIndex 是拿掉这个分类之后，它应该排在第几个（从 0 开始）
    suspend fun moveCategory(id: Long, newIndex: Int) = dao.moveCategory(id, newIndex)

    // 删除分类：deleteEntries 为真，里面的条目一起删；否则条目移到 moveToCategoryId（空表示没分类）
    suspend fun deleteCategory(id: Long, moveToCategoryId: Long?, deleteEntries: Boolean) =
        dao.deleteCategory(id, moveToCategoryId, deleteEntries)

    suspend fun categories(bookId: Long): List<WorldbookCategoryEntity> = dao.categoriesOf(bookId)

    // 去掉条目分类：分类现在是给整本书分的，不再给条目分。
    // 这本书里还留着条目分类的，条目全放进没分类，顺序保持原来读取的顺序，再把这本书的条目分类删掉；没有条目分类时什么也不做
    suspend fun flattenCategories(bookId: Long) {
        val old = dao.categoriesOf(bookId)
        if (old.isEmpty()) return
        val now = clock()
        dao.entriesInReadingOrder(bookId).forEach { dao.moveEntry(it.id, null, Int.MAX_VALUE, now) }
        old.forEach { dao.deleteCategory(it.id, null, false) }
    }

    // ---------- 条目 ----------

    // 标题不能为空。分类不是这本书的，当作没分类。
    // 指定角色或群聊时一个都没绑，条目自动停用，不会变成全局
    suspend fun addEntry(bookId: Long, draft: WorldbookEntryDraft): Long? {
        val title = draft.title.trim()
        if (title.isEmpty() || dao.bookById(bookId) == null) return null
        val now = clock()
        val entry = build(draft, title, validCategory(bookId, draft.categoryId))
            .copy(worldbookId = bookId, sortOrder = 0, createdAt = now, updatedAt = now)
        val id = dao.appendEntry(entry)
        dao.touchBook(bookId, now)
        return id
    }

    // 保存编辑：分类换了，条目放到新分类的最后；没换，排序位置不动
    suspend fun updateEntry(id: Long, draft: WorldbookEntryDraft): Boolean {
        val old = dao.entryById(id) ?: return false
        val title = draft.title.trim()
        if (title.isEmpty()) return false
        val now = clock()
        val newCategory = validCategory(old.worldbookId, draft.categoryId)
        val built = build(draft, title, newCategory).copy(
            id = id,
            worldbookId = old.worldbookId,
            sortOrder = old.sortOrder,
            createdAt = old.createdAt,
            updatedAt = now,
        )
        dao.saveEntry(built, newCategory, now)
        dao.touchBook(old.worldbookId, now)
        return true
    }

    // 打开一个指定角色或群聊却没绑任何人的条目会被拒绝（返回 false）
    suspend fun setEntryEnabled(id: Long, enabled: Boolean): Boolean {
        val old = dao.entryById(id) ?: return false
        if (enabled && old.scope != WorldbookScope.GLOBAL && WorldbookIdList.parse(old.bindIds).isEmpty()) return false
        val now = clock()
        dao.updateEntry(old.copy(enabled = enabled, updatedAt = now))
        dao.touchBook(old.worldbookId, now)
        return true
    }

    // 把条目放到某个分类（空表示没分类）的新位置；newIndex 是拿掉这个条目之后，它应该排在第几个（从 0 开始）
    suspend fun moveEntry(id: Long, categoryId: Long?, newIndex: Int) {
        val old = dao.entryById(id) ?: return
        val now = clock()
        dao.moveEntry(id, validCategory(old.worldbookId, categoryId), newIndex, now)
        dao.touchBook(old.worldbookId, now)
    }

    suspend fun deleteEntry(id: Long) {
        val old = dao.entryById(id) ?: return
        dao.deleteEntry(id)
        dao.touchBook(old.worldbookId, clock())
    }

    suspend fun entry(id: Long): WorldbookEntryEntity? = dao.entryById(id)

    suspend fun entryCount(bookId: Long): Int = dao.countEntries(bookId)

    // 整本书按「分类顺序、条目顺序」分页，没分类的在最后
    suspend fun entriesPage(bookId: Long, offset: Int, limit: Int = PAGE_SIZE): List<WorldbookEntryEntity> =
        dao.entriesPage(bookId, limit, offset)

    // 某个分类（空表示没分类）里的条目分页
    suspend fun entriesOfCategoryPage(
        bookId: Long,
        categoryId: Long?,
        offset: Int,
        limit: Int = PAGE_SIZE,
    ): List<WorldbookEntryEntity> =
        if (categoryId == null) {
            dao.uncategorizedEntriesPage(bookId, limit, offset)
        } else {
            dao.entriesOfCategoryPage(bookId, categoryId, limit, offset)
        }

    suspend fun categoryEntryCount(bookId: Long, categoryId: Long?): Int =
        if (categoryId == null) dao.countUncategorizedEntries(bookId) else dao.countEntriesOfCategory(bookId, categoryId)

    // 搜索标题和正文
    suspend fun searchEntries(bookId: Long, keyword: String, limit: Int = PAGE_SIZE): List<WorldbookEntryEntity> {
        val trimmed = keyword.trim()
        return if (trimmed.isEmpty()) emptyList() else dao.searchEntries(bookId, trimmed, limit)
    }

    // 整本书的条目，按读取顺序（给读取接入用，P5-4）
    suspend fun entriesInReadingOrder(bookId: Long): List<WorldbookEntryEntity> = dao.entriesInReadingOrder(bookId)

    // ---------- 角色、群聊被删除 ----------

    // 角色被删除（删角色时由清理登记处自动调用同样的动作）：条目里绑定了它的，把它去掉；只剩它一个的条目停用。返回改了几个条目
    suspend fun onCharacterDeleted(characterId: Long): Int =
        dao.unbindOwner(WorldbookScope.CHARACTER, characterId, clock())

    // 群聊被删除：同上。群聊做好后，在删除群聊的清理里调用
    suspend fun onGroupDeleted(groupId: Long): Int =
        dao.unbindOwner(WorldbookScope.GROUP, groupId, clock())

    // ---------- 内部 ----------

    private suspend fun validCategory(bookId: Long, categoryId: Long?): Long? =
        categoryId?.let { dao.categoryById(it) }?.takeIf { it.worldbookId == bookId }?.id

    private fun build(draft: WorldbookEntryDraft, title: String, categoryId: Long?): WorldbookEntryEntity {
        val global = draft.scope == WorldbookScope.GLOBAL
        val scope = if (global || draft.scope == WorldbookScope.CHARACTER || draft.scope == WorldbookScope.GROUP) {
            draft.scope
        } else {
            WorldbookScope.GLOBAL
        }
        val bindIds = if (scope == WorldbookScope.GLOBAL) emptyList() else draft.bindIds.distinct()
        val triggerMode = if (draft.triggerMode == WorldbookTrigger.KEYWORD) WorldbookTrigger.KEYWORD else WorldbookTrigger.ALWAYS
        return WorldbookEntryEntity(
            worldbookId = 0,
            categoryId = categoryId,
            title = title,
            body = draft.body,
            enabled = draft.enabled && (scope == WorldbookScope.GLOBAL || bindIds.isNotEmpty()),
            sortOrder = 0,
            scope = scope,
            bindIds = WorldbookIdList.format(bindIds),
            triggerMode = triggerMode,
            keywords = WorldbookKeywords.format(draft.keywords),
            createdAt = 0,
            updatedAt = 0,
            injectOrder = WorldbookInject.clamp(draft.injectOrder),
        )
    }

    companion object {
        const val PAGE_SIZE = 40
    }
}
