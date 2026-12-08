package com.island.phone.app.worldbook

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.island.phone.data.db.preset.WorldbookMountEntity
import com.island.phone.data.db.worldbook.WorldbookEntity
import com.island.phone.data.db.worldbook.WorldbookEntryEntity
import com.island.phone.data.db.worldbook.WorldbookScope
import com.island.phone.data.worldbook.WorldbookEntryDraft
import com.island.phone.data.worldbook.WorldbookMountRepository
import com.island.phone.data.worldbook.WorldbookRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// 一本世界书详情页的状态：条目（一整列，不分类）、使用情况。条目先读 40 条，点「显示更多」再读 40 条。
// 分类是给整本书分的，不在这里；打开时如果这本书还留着旧的条目分类，会先整理掉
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
    var entries by mutableStateOf<List<WorldbookEntryEntity>>(emptyList())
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

    private var shownCount = WorldbookRepository.PAGE_SIZE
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
        repo.flattenCategories(bookId)
        val total = repo.entryCount(bookId)
        totalEntries = total
        entries = if (total == 0) emptyList() else repo.entriesPage(bookId, 0, shownCount)
        usage = mounts.mountsOfBook(bookId)
        refreshSearch()
        loaded = true
    }

    fun showMore() {
        shownCount += WorldbookRepository.PAGE_SIZE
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

    fun moveEntry(id: Long, newIndex: Int) {
        scope.launch {
            repo.moveEntry(id, null, newIndex)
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
}
