package com.island.phone.app.yunian.memory

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemorySummaryEntity
import com.island.phone.data.settings.YunianPrefsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException

// 总结页面里要显示的文字：覆盖的时间段怎么写、引用的记忆编号怎么读
object SummaryLabels {

    private fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

    private fun full(d: LocalDate): String = "${d.year}年${d.monthValue}月${d.dayOfMonth}日"

    // 起止都没有就写「时间不详」；同一天只写一天；同一年后半段省掉年份
    fun period(summary: MemorySummaryEntity): String {
        val start = summary.coverStart
        val end = summary.coverEnd
        val first = start ?: end ?: return "时间不详"
        val last = end ?: start ?: first
        val a = day(first)
        val b = day(last)
        return when {
            a == b -> full(a)
            a.year == b.year -> full(a) + " – " + "${b.monthValue}月${b.dayOfMonth}日"
            else -> full(a) + " – " + full(b)
        }
    }

    // 引用的记忆编号存成一串数字，数字写成 1 还是 "1" 都认
    fun eventIds(json: String): List<Long> =
        Regex("\\d+").findAll(json).mapNotNull { it.value.toLongOrNull() }.distinct().toList()
}

// 屿年总结列表页的状态（P8-4）：只看这个角色的阶段总结，没有「全部角色」
class MemorySummaryListState(
    private val db: IslandDatabase,
    private val yunian: YunianPrefsStore,
    private val scope: CoroutineScope,
) {
    var loaded by mutableStateOf(false)
        private set
    var roles by mutableStateOf<List<CharacterEntity>>(emptyList())
        private set
    var selectedId by mutableStateOf<Long?>(null)
        private set
    var summaries by mutableStateOf<List<MemorySummaryEntity>>(emptyList())
        private set

    val roleName: String
        get() = roles.firstOrNull { it.id == selectedId }?.name.orEmpty()

    private var generation = 0

    fun start() {
        act {
            val list = db.characterDao().allRoles()
            roles = list
            val remembered = yunian.lastCharacter()
            selectedId = list.firstOrNull { it.id == remembered }?.id ?: list.firstOrNull()?.id
            load()
            loaded = true
        }
    }

    fun selectRole(id: Long) {
        if (id == selectedId) return
        selectedId = id
        act {
            yunian.setLastCharacter(id)
            load()
        }
    }

    private suspend fun load() {
        val gen = ++generation
        val owner = selectedId
        val list = if (owner == null) {
            emptyList()
        } else {
            db.memoryAuxDao().summariesOf(MemoryOwnerScope.CHARACTER, owner)
        }
        if (gen != generation) return
        summaries = list
    }

    private fun act(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 读不出来就保持原样
            }
        }
    }
}

// 一条总结详情页的状态：正文（你改过的优先，没改过显示模型整理的）、引用的记忆、编辑、恢复、删除。
// 引用的记忆只列同一个角色名下、没删除的
class MemorySummaryDetailState(
    private val db: IslandDatabase,
    private val id: Long,
    private val scope: CoroutineScope,
) {
    var loaded by mutableStateOf(false)
        private set
    var summary by mutableStateOf<MemorySummaryEntity?>(null)
        private set
    var events by mutableStateOf<List<MemoryRecordEntity>>(emptyList())
        private set
    var message by mutableStateOf<String?>(null)

    // 每改动一次加一，页面看到数字变了就通知总结列表重新读
    var changeCount by mutableStateOf(0)
        private set

    // 是不是用户改过正文
    val edited: Boolean
        get() = summary?.userText?.isNotBlank() == true

    val shownText: String
        get() {
            val s = summary ?: return ""
            return s.userText?.takeIf { it.isNotBlank() } ?: s.modelText
        }

    fun start() {
        act {
            load()
            loaded = true
        }
    }

    // 保存编辑：写进「你改的版本」，标成人工确认；模型整理的版本原样留着，随时能恢复
    fun save(text: String) {
        act {
            val current = summary ?: return@act
            val clean = text.trim()
            if (clean.isEmpty()) {
                message = "内容不能为空"
                return@act
            }
            db.memoryAuxDao().updateSummary(
                current.copy(userText = clean, confirmed = true, updatedAt = System.currentTimeMillis()),
            )
            changeCount += 1
            message = "已保存"
            load()
        }
    }

    // 恢复到模型整理的版本：去掉你改的内容，不再算人工确认
    fun restore() {
        act {
            val current = summary ?: return@act
            db.memoryAuxDao().updateSummary(
                current.copy(userText = null, confirmed = false, updatedAt = System.currentTimeMillis()),
            )
            changeCount += 1
            message = "已恢复"
            load()
        }
    }

    // 删除这条总结；删掉后页面看到总结没了就自己退出
    fun delete() {
        act {
            db.memoryAuxDao().deleteSummary(id)
            changeCount += 1
            summary = null
        }
    }

    private suspend fun load() {
        val s = db.memoryAuxDao().summaryById(id)
        if (s == null) {
            summary = null
            events = emptyList()
            return
        }
        val ids = SummaryLabels.eventIds(s.eventMemoryIds)
        val byId = HashMap<Long, MemoryRecordEntity>()
        ids.chunked(CHUNK).forEach { chunk ->
            db.memoryDao().recordsByIds(chunk).forEach { byId[it.id] = it }
        }
        val list = ids.mapNotNull { byId[it] }.filter {
            it.ownerScope == s.ownerScope && it.ownerId == s.ownerId && it.status != MemoryStatus.DELETED
        }
        summary = s
        events = list
    }

    private fun act(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "没有完成"
            }
        }
    }

    private companion object {
        const val CHUNK = 400
    }
}
