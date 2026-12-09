package com.island.phone.app.yunian.memory

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.island.phone.ai.context.SettingsOwner
import com.island.phone.ai.memory.input.MemorySummaryRule
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.settings.MemoryDepthNumbers
import com.island.phone.data.settings.MemorySettingsStore
import com.island.phone.data.settings.MemorySummaryPrefsStore
import com.island.phone.data.settings.YunianPrefsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

// 屿年「记忆设置」页的状态（P8-7）：先选角色，再改这个角色的自动总结触发数字、记忆深度五个数字、总结补充。
// 各角色各存各的。所有数字都由用户自己填，没填就是空，不给默认值
class MemorySettingsState(
    private val db: IslandDatabase,
    private val yunian: YunianPrefsStore,
    private val summaryPrefs: MemorySummaryPrefsStore,
    private val store: MemorySettingsStore,
    private val scope: CoroutineScope,
) {
    var loaded by mutableStateOf(false)
        private set
    var roles by mutableStateOf<List<CharacterEntity>>(emptyList())
        private set
    var selectedId by mutableStateOf<Long?>(null)
        private set
    var triggerCount by mutableStateOf<Int?>(null)
        private set
    var triggerIdle by mutableStateOf<Int?>(null)
        private set
    var depth by mutableStateOf(MemoryDepthNumbers(null, null, null, null, null))
        private set
    var supplements by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var message by mutableStateOf<String?>(null)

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

    // 自动总结的两个数字：多少条总结一次、多久没消息就总结。空就是清掉，对应的触发就不再自动起
    fun saveTrigger(count: Int?, idleMinutes: Int?) {
        act {
            val id = selectedId ?: return@act
            summaryPrefs.set(MemoryOwnerScope.CHARACTER, id, MemorySummaryRule(count, idleMinutes))
            message = "已保存"
            load()
        }
    }

    fun saveDepth(numbers: MemoryDepthNumbers) {
        act {
            val id = selectedId ?: return@act
            store.setDepth(SettingsOwner.character(id), numbers)
            message = "已保存"
            load()
        }
    }

    // 总结补充：按「角色 × 总结任务」存，空文字就是清掉
    fun saveSupplement(task: String, text: String) {
        act {
            val id = selectedId ?: return@act
            store.setSupplement(SettingsOwner.character(id), task, text)
            message = "已保存"
            load()
        }
    }

    private suspend fun load() {
        val gen = ++generation
        val id = selectedId
        var count: Int? = null
        var idle: Int? = null
        var numbers = MemoryDepthNumbers(null, null, null, null, null)
        var texts: Map<String, String> = emptyMap()
        if (id != null) {
            val rule = summaryPrefs.get(MemoryOwnerScope.CHARACTER, id)
            count = rule.validCount
            idle = rule.validIdleMinutes
            val owner = SettingsOwner.character(id)
            numbers = store.depth(owner)
            texts = TASKS.associate { it.first to store.supplement(owner, it.first) }
        }
        if (gen != generation) return
        triggerCount = count
        triggerIdle = idle
        depth = numbers
        supplements = texts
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

    companion object {
        // 总结任务的内部名和显示名
        val TASKS = listOf(
            "chat_summary" to "聊天总结",
            "encounter_summary" to "相遇总结",
            "dream_summary" to "梦境总结",
        )
    }
}
