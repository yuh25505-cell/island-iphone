package com.island.phone.app.yunian.memory

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.island.phone.ai.memory.edit.MemoryEditor
import com.island.phone.ai.memory.merge.MemoryListCodec
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.memory.MemoryLinkEntity
import com.island.phone.data.db.memory.MemoryLinkType
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.TimePrecision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

// 详情页里「关联记忆」的一行
class RelatedMemory(val id: Long, val text: String, val kind: String)

// 屿年记忆详情页的状态（P8-2）。只读这一条记忆和它的来源、关联；改、删、撤销都交给 MemoryEditor。
// 关联记忆只显示同一个角色名下的。onChanged 在记忆被改过、删过、撤销过之后叫一下，让总览重新读
class MemoryDetailState(
    private val db: IslandDatabase,
    private val editor: MemoryEditor,
    private val id: Long,
    private val scope: CoroutineScope,
    private val onChanged: () -> Unit,
) {
    var loaded by mutableStateOf(false)
        private set
    var record by mutableStateOf<MemoryRecordEntity?>(null)
        private set
    var peopleNames by mutableStateOf<List<String>>(emptyList())
        private set
    var sources by mutableStateOf<List<String>>(emptyList())
        private set
    var related by mutableStateOf<List<RelatedMemory>>(emptyList())
        private set
    var canUndo by mutableStateOf(false)
        private set
    var gone by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)

    fun load() {
        scope.launch { reload() }
    }

    fun edit(change: MemoryEditor.Change) {
        scope.launch {
            val ok = editor.edit(id, change)
            if (ok) onChanged()
            message = if (ok) "已保存" else "未完成"
            reload()
        }
    }

    fun undo() {
        scope.launch {
            val ok = editor.undo(id)
            if (ok) onChanged()
            message = if (ok) "已撤销" else "未完成"
            reload()
        }
    }

    fun delete() {
        scope.launch {
            val ok = editor.delete(id)
            if (ok) {
                onChanged()
                gone = true
            } else {
                message = "未完成"
            }
        }
    }

    private suspend fun reload() {
        val dao = db.memoryDao()
        val r = dao.recordById(id)
        if (r == null || r.status == MemoryStatus.DELETED) {
            record = null
            loaded = true
            return
        }

        val names = HashMap<String, String>()
        db.characterDao().all().forEach { names["char:${it.id}"] = it.name }
        db.personaDao().all().forEach { names["persona:${it.id}"] = it.name }
        val people = MemoryListCodec.decode(r.peopleIds).mapNotNull { token ->
            if (token.startsWith("unknown:")) {
                token.removePrefix("unknown:").takeIf { it.isNotBlank() }
            } else {
                names[token]
            }
        }

        val sourceLines = dao.sourcesOf(id).map { s ->
            MemoryLabels.sourceName(s.sourceApp) + " " + s.sourceRecordId.substringAfter('#', s.sourceRecordId)
        }

        val links = dao.linksOf(id)
        val otherIds = links.map { otherOf(it) }.filter { it != id }.distinct()
        val others: Map<Long, MemoryRecordEntity> = if (otherIds.isEmpty()) {
            emptyMap()
        } else {
            dao.recordsByIds(otherIds)
                .filter { it.status != MemoryStatus.DELETED && it.ownerScope == r.ownerScope && it.ownerId == r.ownerId }
                .associateBy { it.id }
        }
        val relatedLines = links.mapNotNull { link ->
            val other = others[otherOf(link)] ?: return@mapNotNull null
            RelatedMemory(other.id, other.summary.ifBlank { other.content }, linkName(link))
        }.distinctBy { it.id }

        val undoable = editor.undoable(id)

        record = r
        peopleNames = people
        sources = sourceLines
        related = relatedLines
        canUndo = undoable
        loaded = true
    }

    private fun otherOf(link: MemoryLinkEntity): Long = if (link.fromId == id) link.toId else link.fromId

    private fun linkName(link: MemoryLinkEntity): String = when (link.linkType) {
        MemoryLinkType.SAME_EVENT -> "同一事件"
        MemoryLinkType.FOLLOW_UP -> if (link.fromId == id) "后来" else "之前"
        MemoryLinkType.SAME_PERSON -> "同一个人"
        MemoryLinkType.FULFILLS -> "兑现"
        else -> "相关"
    }
}

// 详情页上「发生时间」怎么写：按精度写到年、月、日或分钟，不凭空写出更细的
fun detailTimeText(r: MemoryRecordEntity): String {
    val start = r.eventTimeStart ?: return r.rawTimeText?.takeIf { it.isNotBlank() } ?: "时间不详"
    val first = stamp(start, r.timePrecision)
    val end = r.eventTimeEnd ?: return first
    val last = stamp(end, r.timePrecision)
    return if (last == first) first else "$first 至 $last"
}

private fun stamp(ms: Long, precision: Int): String {
    val d = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    return when (precision) {
        TimePrecision.YEAR -> "${d.year}年"
        TimePrecision.MONTH -> "${d.year}年${d.monthValue}月"
        TimePrecision.MINUTE, TimePrecision.SECOND ->
            "${d.year}年${d.monthValue}月${d.dayOfMonth}日 " +
                d.hour.toString().padStart(2, '0') + ":" + d.minute.toString().padStart(2, '0')
        else -> "${d.year}年${d.monthValue}月${d.dayOfMonth}日"
    }
}

// 时间依据写成中文；空的不显示，认不得的原样显示
fun basisText(basis: String): String? = when (basis.trim().lowercase()) {
    "" -> null
    "source_time" -> "来自原始消息时间"
    "unknown" -> "依据不详"
    "explicit" -> "原话写明"
    "inferred" -> "模型推断"
    "relative" -> "按相对时间推算"
    else -> basis
}
