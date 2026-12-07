package com.island.phone.app.worldbook

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.island.phone.data.db.preset.WorldbookMountEntity
import com.island.phone.data.db.worldbook.WorldbookCategoryEntity
import com.island.phone.data.db.worldbook.WorldbookEntity
import com.island.phone.data.db.worldbook.WorldbookEntryEntity
import com.island.phone.data.db.worldbook.WorldbookScope
import com.island.phone.data.worldbook.WorldbookEntryDraft
import com.island.phone.data.worldbook.WorldbookMountRepository
import com.island.phone.data.worldbook.WorldbookRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// 详情页里一段：一个分类（空表示没分类）、它一共多少条、已经读出来的前几条
data class WorldbookSection(
    val categoryId: Long?,
    val name: String,
    val total: Int,
    val entries: List<WorldbookEntryEntity>,
)

// 一本世界书详情页的状态：条目、分类、使用情况。条目按分类分段，每段先读 40 条，点「显示更多」再读 40 条
class WorldbookDetailState(
    val bookId: Long,
    private val repo: WorldbookRepository,
    private val mounts: WorldbookMountRepository,
    private val scope: CoroutineScope,
) {
    var book by mutableStateOf<WorldbookEntity?>(null)
        private set
    var missing by mutableStateOf(false)
        private set
    var loaded by mutableStateOf(false)
        private set
    var categories by mutableStateOf<List<WorldbookCategoryEntity>>(emptyList())
        private set
    var sections by mutableStateOf<List<WorldbookSection>>(emptyList())
        private set
    var totalEntries by mutableIntStateOf(0)
        private set
    var usage by mutableStateOf<List<WorldbookMountEntity>>(emptyList())
        private set
    var query by mutableStateOf("")
        private set
    var results by mutableStateOf<List<WorldbookEntryEntity>>(emptyList())
        private set

    var toastText by mutableStateOf("")
        private set
    var toastOn by mutableStateOf(false)

    private val shown = HashMap<Long, Int>()
    private var searchJob: Job? = null

    fun say(text: String) {
        toastText = text
        toastOn = true
    }

    fun reload() {
        scope.launch { load() }
    }

    private suspend fun load() {
        val current = repo.book(bookId)
        if (current == null) {
            missing = true
            return
        }
        book = current
        val list = repo.categories(bookId)
        categories = list
        val built = ArrayList<WorldbookSection>()
        list.forEach { built.add(section(it.id, it.name)) }
        built.add(section(null, ""))
        sections = built
        totalEntries = repo.entryCount(bookId)
        usage = mounts.mountsOfBook(bookId)
        refreshSearch()
        loaded = true
    }

    private suspend fun section(categoryId: Long?, name: String): WorldbookSection {
        val total = repo.categoryEntryCount(bookId, categoryId)
        val want = shown[categoryId ?: NONE] ?: WorldbookRepository.PAGE_SIZE
        val rows = if (total == 0) emptyList() else repo.entriesOfCategoryPage(bookId, categoryId, 0, want)
        return WorldbookSection(categoryId, name, total, rows)
    }

    fun showMore(categoryId: Long?) {
        val key = categoryId ?: NONE
        shown[key] = (shown[key] ?: WorldbookRepository.PAGE_SIZE) + WorldbookRepository.PAGE_SIZE
        reload()
    }

    fun search(text: String) {
        query = text
        searchJob?.cancel()
        searchJob = scope.launch { refreshSearch() }
    }

    private suspend fun refreshSearch() {
        results = if (query.isBlank()) emptyList() else repo.searchEntries(bookId, query, 100)
    }

    private suspend fun afterChange() {
        WorldbookRevision.bump()
        load()
    }

    // ---------- 条目 ----------

    fun saveEntry(entry: WorldbookEntryEntity?, draft: WorldbookEntryDraft) {
        scope.launch {
            val ok = if (entry == null) repo.addEntry(bookId, draft) != null else repo.updateEntry(entry.id, draft)
            val noOwner = draft.scope != WorldbookScope.GLOBAL && draft.bindIds.isEmpty() && draft.enabled
            say(if (!ok) "保存失败" else if (noOwner) "没选对象，已先停用" else "已保存")
            afterChange()
        }
    }

    fun toggleEntry(entry: WorldbookEntryEntity, enabled: Boolean) {
        scope.launch {
            val ok = repo.setEntryEnabled(entry.id, enabled)
            if (!ok) say("先选好对象再打开")
            afterChange()
        }
    }

    fun deleteEntry(id: Long) {
        scope.launch {
            repo.deleteEntry(id)
            say("已删除")
            afterChange()
        }
    }

    fun moveEntry(id: Long, categoryId: Long?, newIndex: Int) {
        scope.launch {
            repo.moveEntry(id, categoryId, newIndex)
            afterChange()
        }
    }

    // ---------- 分类 ----------

    fun addCategory(name: String) {
        scope.launch {
            val id = repo.addCategory(bookId, name)
            say(if (id != null) "已新建" else "新建失败")
            afterChange()
        }
    }

    fun renameCategory(id: Long, name: String) {
        scope.launch {
            val ok = repo.renameCategory(id, name)
            say(if (ok) "已改名" else "改名失败")
            afterChange()
        }
    }

    fun moveCategory(id: Long, newIndex: Int) {
        scope.launch {
            repo.moveCategory(id, newIndex)
            afterChange()
        }
    }

    fun deleteCategory(id: Long, moveToCategoryId: Long?, deleteEntries: Boolean) {
        scope.launch {
            repo.deleteCategory(id, moveToCategoryId, deleteEntries)
            say("已删除")
            afterChange()
        }
    }

    // ---------- 整本书 ----------

    fun renameBook(name: String) {
        scope.launch {
            val ok = repo.renameBook(bookId, name)
            say(if (ok) "已改名" else "改名失败")
            afterChange()
        }
    }

    fun deleteBook() {
        scope.launch {
            repo.deleteBook(bookId)
            WorldbookRevision.bump()
            missing = true
        }
    }

    companion object {
        private const val NONE = -1L
    }
}
