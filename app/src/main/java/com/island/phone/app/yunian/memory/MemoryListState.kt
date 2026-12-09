package com.island.phone.app.yunian.memory

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.island.phone.core.text.CjkBigramTokenizer
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.settings.YunianPrefsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

// 四张统计卡，点哪张，下面的列表就按它过滤
enum class MemoryCard { ALL, TODAY, PENDING, NO_VECTOR }

class MemoryStats(val total: Int, val today: Int, val pending: Int, val noVector: Int)

class MemoryPerson(val name: String, val avatar: String?)

// 时间轴：月份小标题和一条条记忆交替排着
sealed interface TimelineItem {
    val key: String

    class Month(val label: String, override val key: String) : TimelineItem

    class Row(val record: MemoryRecordEntity) : TimelineItem {
        override val key: String = "r:${record.id}"
    }
}

fun buildTimeline(records: List<MemoryRecordEntity>): List<TimelineItem> {
    val out = ArrayList<TimelineItem>()
    var lastKey: String? = null
    for (record in records) {
        val time = MemoryLabels.sortTime(record)
        val monthKey = MemoryLabels.monthKey(time)
        if (monthKey != lastKey) {
            out.add(TimelineItem.Month(MemoryLabels.monthLabel(time), "m:$monthKey:${out.size}"))
            lastKey = monthKey
        }
        out.add(TimelineItem.Row(record))
    }
    return out
}

// 屿年记忆总览的状态。所有查询都带「这个角色」的条件，一屏里永远只有一个角色的记忆。
// 每次重新读都会换一个新的「代号」，慢的旧结果回来时发现代号不对就丢掉，不会盖掉新结果
class MemoryListState(
    private val db: IslandDatabase,
    private val prefs: YunianPrefsStore,
    private val scope: CoroutineScope,
) {
    var rolesLoaded by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    var roles by mutableStateOf<List<CharacterEntity>>(emptyList())
        private set
    var selectedId by mutableStateOf<Long?>(null)
        private set
    var people by mutableStateOf<Map<String, MemoryPerson>>(emptyMap())
        private set

    var stats by mutableStateOf(MemoryStats(0, 0, 0, 0))
        private set
    var records by mutableStateOf<List<MemoryRecordEntity>>(emptyList())
        private set
    var hasMore by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var sources by mutableStateOf<List<String>>(emptyList())
        private set

    var query by mutableStateOf("")
    var card by mutableStateOf(MemoryCard.ALL)
        private set
    var statusFilter by mutableStateOf<Int?>(null)
        private set
    var typeFilter by mutableStateOf<Int?>(null)
        private set
    var sourceFilter by mutableStateOf<String?>(null)
        private set

    val hasFilter: Boolean
        get() = statusFilter != null || typeFilter != null || sourceFilter != null

    private var generation = 0
    private var params: Params? = null
    private var fetched = 0
    private var loadingMore = false

    private class Params(
        val owner: Long,
        val status: Int?,
        val type: Int?,
        val source: String?,
        val since: Long?,
        val noVector: Int,
        val ids: List<Long>?,
    )

    fun start() {
        scope.launch {
            val allPeople = HashMap<String, MemoryPerson>()
            db.characterDao().all().forEach { allPeople["char:${it.id}"] = MemoryPerson(it.name, it.avatarPath) }
            db.personaDao().all().forEach { allPeople["persona:${it.id}"] = MemoryPerson(it.name, it.avatarPath) }
            people = allPeople
            val list = db.characterDao().allRoles()
            roles = list
            val remembered = prefs.lastCharacter()
            selectedId = list.firstOrNull { it.id == remembered }?.id ?: list.firstOrNull()?.id
            rolesLoaded = true
            load()
            ready = true
        }
    }

    fun reload() {
        scope.launch { load() }
    }

    fun selectRole(id: Long) {
        if (id == selectedId) return
        selectedId = id
        card = MemoryCard.ALL
        statusFilter = null
        typeFilter = null
        sourceFilter = null
        scope.launch {
            prefs.setLastCharacter(id)
            load()
        }
    }

    fun pickCard(value: MemoryCard) {
        card = if (card == value) MemoryCard.ALL else value
        if (card == MemoryCard.PENDING) statusFilter = null
        reload()
    }

    fun setStatus(value: Int?) {
        statusFilter = value
        if (value != null && card == MemoryCard.PENDING) card = MemoryCard.ALL
        reload()
    }

    fun setType(value: Int?) {
        typeFilter = value
        reload()
    }

    fun setSource(value: String?) {
        sourceFilter = value
        reload()
    }

    fun clearFilters() {
        statusFilter = null
        typeFilter = null
        sourceFilter = null
        reload()
    }

    fun loadMore() {
        val p = params ?: return
        if (!hasMore || loading || loadingMore) return
        loadingMore = true
        val gen = generation
        scope.launch {
            val rows = page(p, fetched)
            loadingMore = false
            if (gen != generation) return@launch
            fetched += rows.size
            records = (records + rows).distinctBy { it.id }
            hasMore = rows.size == PAGE
        }
    }

    private suspend fun load() {
        val gen = ++generation
        val owner = selectedId
        if (owner == null) {
            params = null
            fetched = 0
            records = emptyList()
            hasMore = false
            stats = MemoryStats(0, 0, 0, 0)
            sources = emptyList()
            loading = false
            return
        }
        loading = true
        val effectiveStatus = if (card == MemoryCard.PENDING) MemoryStatus.PENDING else statusFilter
        val p = Params(
            owner = owner,
            status = effectiveStatus,
            type = typeFilter,
            source = sourceFilter,
            since = if (card == MemoryCard.TODAY) startOfToday() else null,
            noVector = if (card == MemoryCard.NO_VECTOR) 1 else 0,
            ids = searchIds(owner),
        )
        val rows = page(p, 0)
        val newStats = loadStats(owner)
        val newSources = db.memoryDao().sourceAppsOfOwner(MemoryOwnerScope.CHARACTER, owner)
        if (gen != generation) return
        params = p
        fetched = rows.size
        records = rows
        hasMore = rows.size == PAGE
        stats = newStats
        sources = newSources
        loading = false
    }

    // 搜索框是空的返回空（不限制）；搜得出来就只在这个角色名下找
    private suspend fun searchIds(owner: Long): List<Long>? {
        val text = query.trim()
        if (text.isEmpty()) return null
        val match = CjkBigramTokenizer.matchQuery(text)
        if (match.isEmpty()) return emptyList()
        return db.memoryDao().searchOwnedIds(match, MemoryOwnerScope.CHARACTER, owner, SEARCH_LIMIT)
    }

    private suspend fun page(p: Params, offset: Int): List<MemoryRecordEntity> =
        db.memoryDao().overviewPage(
            scope = MemoryOwnerScope.CHARACTER,
            ownerId = p.owner,
            status = p.status,
            type = p.type,
            sourceApp = p.source,
            since = p.since,
            noVector = p.noVector,
            useIds = if (p.ids != null) 1 else 0,
            ids = p.ids ?: emptyList(),
            limit = PAGE,
            offset = offset,
        )

    private suspend fun count(
        owner: Long,
        status: Int? = null,
        since: Long? = null,
        noVector: Int = 0,
    ): Int = db.memoryDao().overviewCount(
        scope = MemoryOwnerScope.CHARACTER,
        ownerId = owner,
        status = status,
        type = null,
        sourceApp = null,
        since = since,
        noVector = noVector,
        useIds = 0,
        ids = emptyList(),
    )

    private suspend fun loadStats(owner: Long): MemoryStats = MemoryStats(
        total = count(owner),
        today = count(owner, since = startOfToday()),
        pending = count(owner, status = MemoryStatus.PENDING),
        noVector = count(owner, noVector = 1),
    )

    private fun startOfToday(): Long =
        LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private companion object {
        const val PAGE = 40
        const val SEARCH_LIMIT = 500
    }
}
