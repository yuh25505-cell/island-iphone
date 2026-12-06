package com.island.phone.app.preset

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.island.phone.IslandApplication
import com.island.phone.ai.context.ContextReadRequest
import com.island.phone.ai.prompt.PromptBuild
import com.island.phone.ai.prompt.PromptBuilder
import com.island.phone.ai.prompt.PromptContext
import com.island.phone.ai.prompt.check.CheckKind
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.character.PersonaEntity
import com.island.phone.data.db.preset.MountOwner
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetItemVersionEntity
import com.island.phone.data.db.preset.PresetProfileEntity
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.preset.PresetItemDraft
import com.island.phone.data.preset.PresetItemEdit
import com.island.phone.data.preset.PresetItemResult
import com.island.phone.data.preset.presetTaskLimitsOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

// 预览页里「场景和任务」能选的任务：每个场景下有哪些任务，第一个是默认
object PresetTasks {
    fun of(scene: String): List<Pair<String, String>> = when (scene) {
        PresetScene.CHAT -> listOf("chat" to "私聊", "group" to "群聊", "chat_active" to "主动发消息")
        PresetScene.MEET -> listOf("encounter" to "相遇")
        PresetScene.DREAM -> listOf("dream" to "梦境文游", "dream_if" to "if线番外", "dream_theater" to "番外小剧场")
        PresetScene.MEMORY_SUMMARY -> listOf(
            "chat_summary" to "聊天总结",
            "encounter_summary" to "相遇总结",
            "dream_summary" to "梦境总结",
        )
        else -> listOf(scene to PresetScenes.label(scene))
    }

    // 条目页顶上的分组切换条：只有「记忆总结工具」有，聊天、相遇、栖迟三组互相独立，切换后只显示那一组的条目
    fun groups(scene: String): List<Pair<String, String>> = when (scene) {
        PresetScene.MEMORY_SUMMARY -> listOf(
            "chat_summary" to "聊天",
            "encounter_summary" to "相遇",
            "dream_summary" to "栖迟",
        )
        else -> emptyList()
    }
}

// 预设详情页的状态：条目列表、条目的各种操作、预览（用共用读取加新拼装器真实拼一遍）和体检结果。
// 条目视图和预览视图读同一份数据；预览不另写拼装，直接调 PromptBuilder
class PresetDetailState(
    private val id: Long,
    private val app: IslandApplication,
    private val scope: CoroutineScope,
) {
    private val repo = app.presetRepository
    private val dao = app.database.presetDao()

    var profile by mutableStateOf<PresetProfileEntity?>(null)
        private set
    var items by mutableStateOf<List<PresetItemEntity>>(emptyList())
        private set
    var loaded by mutableStateOf(false)
        private set
    var missing by mutableStateOf(false)
        private set

    var characters by mutableStateOf<List<CharacterEntity>>(emptyList())
        private set
    var personas by mutableStateOf<List<PersonaEntity>>(emptyList())
        private set
    var charId by mutableStateOf<Long?>(null)
        private set
    var personaId by mutableStateOf<Long?>(null)
        private set
    var taskKey by mutableStateOf("")
        private set
    var build by mutableStateOf<PromptBuild?>(null)
        private set
    var building by mutableStateOf(false)
        private set

    var history by mutableStateOf<List<PresetItemVersionEntity>>(emptyList())
        private set

    var toastText by mutableStateOf("")
        private set
    var toastOn by mutableStateOf(false)

    private var ticket = 0

    val tasks: List<Pair<String, String>> get() = PresetTasks.of(profile?.scene.orEmpty())
    val taskLabel: String get() = tasks.firstOrNull { it.first == taskKey }?.second ?: taskKey
    val charLabel: String get() = characters.firstOrNull { it.id == charId }?.name ?: "没有角色"
    val personaLabel: String get() = personas.firstOrNull { it.id == personaId }?.name ?: "没有人设"

    // 分组切换条里的各组（没有分组的预设是空的）和当前是第几组；条目页和预览页共用同一个任务，切一边另一边跟着变
    val groups: List<Pair<String, String>> get() = PresetTasks.groups(profile?.scene.orEmpty())
    val groupIndex: Int get() = groups.indexOfFirst { it.first == taskKey }.coerceAtLeast(0)

    // 条目页显示的条目：有分组的预设只显示当前这一组，加上所有任务都用的条目（比如世界书·最高）；没有分组的显示全部
    val shownItems: List<PresetItemEntity>
        get() = if (groups.isEmpty()) items else items.filter { inCurrentGroup(it) }

    private fun inCurrentGroup(item: PresetItemEntity): Boolean {
        val limits = presetTaskLimitsOf(item)
        return limits.isEmpty() || taskKey in limits
    }

    // 体检提示，一条一行
    val issueLines: List<String>
        get() = build?.report?.issues.orEmpty().map { issue ->
            val name = issue.itemId?.let { itemId -> items.firstOrNull { it.id == itemId }?.displayName }
            val head = kindLabel(issue.kind)
            val tail = listOfNotNull(name, issue.detail.takeIf { it.isNotBlank() }).joinToString("：")
            if (tail.isEmpty()) head else "$head（$tail）"
        }

    fun say(text: String) {
        toastText = text
        toastOn = true
    }

    // 读预设和条目，再把预览重新拼一遍。「记忆总结工具」先把缺的官方条目补齐（旧预设迁移出来的没有聊天总结这一组）
    fun reload() {
        scope.launch {
            val first = repo.profile(id)
            if (first == null) {
                missing = true
                loaded = true
                return@launch
            }
            if (first.scene == PresetScene.MEMORY_SUMMARY) repo.addMissingOfficialItems(id)
            val p = repo.profile(id) ?: first
            profile = p
            items = repo.items(id)
            characters = app.characterRepository.all()
            personas = app.personaRepository.all()
            if (charId == null || characters.none { it.id == charId }) {
                charId = (characters.firstOrNull { !it.isNpc } ?: characters.firstOrNull())?.id
            }
            if (personaId == null || personas.none { it.id == personaId }) {
                personaId = app.personaRepository.current()?.id ?: personas.firstOrNull()?.id
            }
            val list = PresetTasks.of(p.scene)
            if (list.none { it.first == taskKey }) taskKey = list.first().first
            loaded = true
            rebuild()
        }
    }

    fun pickChar(newId: Long) {
        charId = newId
        rebuild()
    }

    fun pickPersona(newId: Long) {
        personaId = newId
        rebuild()
    }

    fun pickTask(key: String) {
        taskKey = key
        rebuild()
    }

    // 用当前选的角色、人设、任务真实拼一遍并体检。拼的过程出错就当没有预览，不影响条目页
    fun rebuild() {
        val p = profile ?: return
        val snapshot = items
        val mine = ++ticket
        scope.launch {
            building = true
            val result = try {
                val char = characters.firstOrNull { it.id == charId }
                val persona = personas.firstOrNull { it.id == personaId }
                val request = ContextReadRequest(
                    appId = p.scene,
                    sceneId = p.scene,
                    taskType = taskKey,
                    characterId = charId,
                    userPersonaId = personaId,
                    presetId = p.id,
                    includeRecentContext = true,
                    includeSummaryMemory = true,
                    includeVectorMemory = true,
                    includeAppData = true,
                )
                val read = app.contextReader.read(request)
                val mounts = dao.mountsOfOwner(p.scene, MountOwner.SCENE, 0L) +
                    (charId?.let { dao.mountsOfOwner(p.scene, MountOwner.CHARACTER, it) } ?: emptyList())
                PromptBuilder.build(
                    items = snapshot,
                    read = read,
                    taskKey = taskKey,
                    scene = p.scene,
                    characterIds = setOfNotNull(charId),
                    mounts = mounts,
                    context = PromptContext(
                        charName = char?.name.orEmpty(),
                        userName = persona?.name.orEmpty(),
                        group = taskKey == "group",
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (mine == ticket) {
                build = result
                building = false
            }
        }
    }

    private fun changed() {
        PresetRevision.bump()
        reload()
    }

    fun rename(name: String) {
        scope.launch {
            repo.rename(id, name)
            changed()
        }
    }

    fun copy() {
        scope.launch {
            val newId = repo.copy(id)
            say(if (newId != null) "已复制" else "复制失败")
            PresetRevision.bump()
        }
    }

    fun restoreAll() {
        scope.launch {
            val ok = repo.restoreProfileDefaults(id)
            say(if (ok) "已恢复默认" else "恢复失败")
            changed()
        }
    }

    // 「记忆总结工具」里把另一组总结复制到当前这一组，复制出来的是独立的一份，之后不同步
    fun copyGroupFrom(sourceTask: String) {
        val target = taskKey
        scope.launch {
            val ok = repo.copyTaskGroup(id, sourceTask, target)
            say(if (ok) "已复制" else "复制失败")
            changed()
        }
    }

    fun toggle(item: PresetItemEntity, on: Boolean) {
        items = items.map { if (it.id == item.id) it.copy(enabled = on) else it }
        scope.launch {
            repo.setEnabled(item.id, on)
            changed()
        }
    }

    // 拖动：newIndex 是拿掉这个条目之后它应该排第几个。先在界面上换好位置，再写进去，松手后不会闪
    fun move(itemId: Long, newIndex: Int) {
        val list = items.toMutableList()
        val from = list.indexOfFirst { it.id == itemId }
        if (from < 0) return
        val moved = list.removeAt(from)
        list.add(newIndex.coerceIn(0, list.size), moved)
        items = list
        scope.launch {
            repo.move(id, itemId, newIndex)
            changed()
        }
    }

    // 条目页拖动：列表里只显示了当前这一组时，把「这一组里的第几个」换算成「整套里的第几个」再去排
    fun moveShown(itemId: Long, newIndex: Int) {
        if (groups.isEmpty()) {
            move(itemId, newIndex)
            return
        }
        val shown = shownItems.filter { it.id != itemId }
        val rest = items.filter { it.id != itemId }
        val target = when {
            shown.isEmpty() -> 0
            newIndex < shown.size -> rest.indexOfFirst { it.id == shown[newIndex].id }
            else -> rest.indexOfFirst { it.id == shown.last().id } + 1
        }
        move(itemId, target.coerceAtLeast(0))
    }

    // 新增条目：有分组的预设里，新增的条目限定在当前这一组的任务里
    fun addItem(name: String, title: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val limit = if (groups.isEmpty()) emptyList() else listOf(taskKey)
        scope.launch {
            val newId = repo.addItem(
                id,
                PresetItemDraft(displayName = trimmed, promptTitle = title.trim().ifEmpty { trimmed }, taskLimit = limit),
            )
            say(if (newId != null) "已新增" else "新增失败")
            changed()
        }
    }

    fun saveItem(itemId: Long, edit: PresetItemEdit) {
        scope.launch {
            val result = repo.updateItem(itemId, edit)
            say(if (result == PresetItemResult.OK) "已保存" else "保存失败")
            changed()
        }
    }

    fun restoreItemDefault(itemId: Long) {
        scope.launch {
            val ok = repo.restoreItemDefault(itemId)
            say(if (ok) "已恢复默认" else "这一条没有默认内容")
            changed()
        }
    }

    fun restoreVersion(itemId: Long, versionId: Long) {
        scope.launch {
            val ok = repo.history.restore(itemId, versionId)
            say(if (ok) "已恢复" else "恢复失败")
            changed()
        }
    }

    fun deleteItem(itemId: Long) {
        scope.launch {
            val ok = repo.deleteItem(itemId)
            say(if (ok) "已删除" else "官方条目不能删除")
            changed()
        }
    }

    fun loadHistory(itemId: Long) {
        scope.launch { history = repo.history.list(itemId) }
    }

    private fun kindLabel(kind: CheckKind): String = when (kind) {
        CheckKind.DUPLICATE_BLOCK -> "内容重复"
        CheckKind.MISSING_DATA -> "缺少资料"
        CheckKind.CROSS_CHARACTER -> "读到了别的角色"
        CheckKind.ILLEGAL_MOUNT -> "世界书挂载不合法"
        CheckKind.FORMAT_NOT_LAST -> "输出格式没有放在最后"
        CheckKind.HIGHEST_NOT_FIRST -> "最高世界书已不在最前"
        CheckKind.EMPTY_ENABLED -> "开着但内容是空的"
        CheckKind.UNEXPANDED_VARIABLE -> "变量没有换掉"
        CheckKind.MOUNT_SLOT_OFF -> "挂载的位置被关掉了"
    }
}
