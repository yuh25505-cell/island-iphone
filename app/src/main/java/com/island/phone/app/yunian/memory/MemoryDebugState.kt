package com.island.phone.app.yunian.memory

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryRecallReceiptEntity
import com.island.phone.data.db.memory.RecallRequestRow
import com.island.phone.data.settings.YunianPrefsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.coroutines.cancellation.CancellationException

// 检索调试页面里要显示的文字
object DebugLabels {
    private val format = DateTimeFormatter.ofPattern("M月d日 HH:mm")

    fun time(ms: Long): String = format.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    fun score(value: Double): String = "%.3f".format(value)

    // 场景编号换成中文；老回执没有场景，返回空字符串
    fun scene(id: String): String = when (id) {
        "" -> ""
        "chat" -> "聊天"
        "meet" -> "相遇"
        "dream" -> "栖迟"
        "memory_summary" -> "记忆总结"
        else -> id
    }
}

// 屿年检索调试列表页的状态（P8-6）：只看这个角色名下的记忆被检索过的每一次，没有「全部角色」
class MemoryDebugListState(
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
    var requests by mutableStateOf<List<RecallRequestRow>>(emptyList())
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
            db.memoryAuxDao().recentRecallRequests(MemoryOwnerScope.CHARACTER, owner, LIMIT)
        }
        if (gen != generation) return
        requests = list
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

    private companion object {
        const val LIMIT = 100
    }
}

// 一条记忆在这次检索里的样子：回执加上这条记忆现在的一句话
class DebugLine(val receipt: MemoryRecallReceiptEntity, val text: String)

// 一次检索的详情页状态：按名次列出查到的每条记忆，分「注入了」和「被挡下」两组；
// 另外带上这一次的查询词和场景（老回执没有，是空字符串）
class MemoryDebugDetailState(
    private val db: IslandDatabase,
    private val requestId: String,
    private val scope: CoroutineScope,
) {
    var loaded by mutableStateOf(false)
        private set
    var picked by mutableStateOf<List<DebugLine>>(emptyList())
        private set
    var blocked by mutableStateOf<List<DebugLine>>(emptyList())
        private set
    var time by mutableStateOf<Long?>(null)
        private set
    var queryText by mutableStateOf("")
        private set
    var sceneName by mutableStateOf("")
        private set

    fun start() {
        scope.launch {
            try {
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 读不出来就显示空
            }
            loaded = true
        }
    }

    private suspend fun load() {
        val receipts = db.memoryAuxDao().receiptsOf(requestId)
        val byId = HashMap<Long, String>()
        receipts.map { it.memoryId }.distinct().chunked(CHUNK).forEach { chunk ->
            db.memoryDao().recordsByIds(chunk).forEach { byId[it.id] = it.summary.ifBlank { it.content } }
        }
        val lines = receipts.map { DebugLine(it, byId[it.memoryId] ?: "这条记忆已经不在了") }
        picked = lines.filter { it.receipt.picked }
        blocked = lines.filter { !it.receipt.picked }
        time = receipts.maxOfOrNull { it.createdAt }
        queryText = receipts.firstOrNull { it.queryText.isNotBlank() }?.queryText.orEmpty()
        sceneName = DebugLabels.scene(receipts.firstOrNull { it.sceneId.isNotBlank() }?.sceneId.orEmpty())
    }

    private companion object {
        const val CHUNK = 400
    }
}
