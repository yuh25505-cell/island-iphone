package com.island.phone.data.preset

import com.island.phone.ai.prompt.DEFAULT_PRESET_ID
import com.island.phone.ai.prompt.PromptModule
import com.island.phone.ai.prompt.PromptPreset
import com.island.phone.ai.prompt.PromptSlot
import com.island.phone.ai.prompt.PromptTask
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetItemSeed
import com.island.phone.data.db.preset.PresetItemSource
import com.island.phone.data.db.preset.PresetItemTag
import com.island.phone.data.db.preset.PresetLimits
import com.island.phone.data.db.preset.PresetProfileEntity
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetSeed
import org.json.JSONArray

// 把代码里自带的默认预设（一套预设装着所有场景）拆成「每个场景一套预设」，给官方预设当起点。只做转换，不碰数据库和界面。
// P4-8 起不再读用户手机里的旧预设存档，也不再读旧版预设文件。
// 规则：
// 1. 没写任务的条目（原来的 A、B 两组，加上自己新增的通用条目）每个叙事场景都拿一份：聊天、相遇、栖迟，以及自己新增过任务条目的其他场景
// 2. 写了任务的条目只去它那个任务所在的场景
// 3. 记忆总结工具只拿「世界书·最高」和相遇、栖迟两个总结任务
// 4. 条目顺序保持当前看到的顺序，排序值按固定间隔重新编号
// 5. 条目的稳定编号用条目名（比如 STYLE），官方预设再把它换成定稿编号；用户自己新增的用 custom_ 开头
internal object OldPresetConverter {

    private val CHAT_TASKS = setOf("chat", "group", "chat_active")
    private val MEET_TASKS = setOf("encounter")
    private val DREAM_TASKS = setOf("dream", "dream_if", "dream_theater")
    private val SUMMARY_TASKS = setOf("encounter_summary", "dream_summary")
    private val BASE_SCENES = listOf(PresetScene.CHAT, PresetScene.MEET, PresetScene.DREAM, PresetScene.MEMORY_SUMMARY)

    private class Built(val oldId: String, val seed: PresetSeed)

    // 任务对应哪个场景；没有对应的官方场景就用任务自己的名字当场景名
    fun sceneOfTask(task: String?): String? = when {
        task == null -> null
        task in CHAT_TASKS -> PresetScene.CHAT
        task in MEET_TASKS -> PresetScene.MEET
        task in DREAM_TASKS -> PresetScene.DREAM
        task in SUMMARY_TASKS -> PresetScene.MEMORY_SUMMARY
        else -> task
    }

    // chatSelectedId 是「聊天」接口位置选的预设，memorySelectedId 是「记忆总结」接口位置选的；没选或选的已被删，就用默认预设。
    // 每个场景只有一套「使用中」：聊天、相遇、栖迟和其他场景跟着聊天的选择，记忆总结工具跟着记忆总结的选择
    fun convert(
        presets: List<PromptPreset>,
        chatSelectedId: String?,
        memorySelectedId: String?,
        now: Long,
    ): List<PresetSeed> {
        if (presets.isEmpty()) return emptyList()
        val fallback = (presets.firstOrNull { it.id == DEFAULT_PRESET_ID } ?: presets.first()).id
        val chatId = chatSelectedId?.takeIf { sel -> presets.any { it.id == sel } } ?: fallback
        val memoryId = memorySelectedId?.takeIf { sel -> presets.any { it.id == sel } } ?: fallback

        val built = ArrayList<Built>()
        presets.forEach { preset ->
            scenesOf(preset).forEach { scene ->
                val profile = PresetProfileEntity(
                    scene = scene,
                    name = profileName(preset, scene),
                    official = preset.id == DEFAULT_PRESET_ID,
                    inUse = false,
                    version = 1,
                    createdAt = now,
                    updatedAt = now,
                )
                built.add(Built(preset.id, PresetSeed(profile, items(modulesFor(preset, scene)))))
            }
        }

        val inUse = HashSet<Int>()
        built.map { it.seed.profile.scene }.distinct().forEach { scene ->
            val wanted = if (scene == PresetScene.MEMORY_SUMMARY) memoryId else chatId
            val indexes = built.indices.filter { built[it].seed.profile.scene == scene }
            inUse.add(indexes.firstOrNull { built[it].oldId == wanted } ?: indexes.first())
        }
        return built.mapIndexed { index, b ->
            if (index in inUse) b.seed.copy(profile = b.seed.profile.copy(inUse = true)) else b.seed
        }
    }

    private fun scenesOf(preset: PromptPreset): List<String> {
        val scenes = LinkedHashSet<String>(BASE_SCENES)
        preset.modules.forEach { m -> sceneOfTask(m.task)?.let { scenes.add(it) } }
        return scenes.toList()
    }

    private fun modulesFor(preset: PromptPreset, scene: String): List<PromptModule> =
        if (scene == PresetScene.MEMORY_SUMMARY) {
            preset.modules.filter { it.slot == PromptSlot.WORLD_TOP || sceneOfTask(it.task) == scene }
        } else {
            preset.modules.filter { it.task == null || sceneOfTask(it.task) == scene }
        }

    private fun sceneName(scene: String): String = when (scene) {
        PresetScene.CHAT -> "聊天预设"
        PresetScene.MEET -> "相遇预设"
        PresetScene.DREAM -> "栖迟预设"
        PresetScene.MEMORY_SUMMARY -> "记忆总结工具"
        else -> (PromptTask.fromKey(scene)?.label ?: scene) + "预设"
    }

    private fun sceneShort(scene: String): String = when (scene) {
        PresetScene.CHAT -> "聊天"
        PresetScene.MEET -> "相遇"
        PresetScene.DREAM -> "栖迟"
        PresetScene.MEMORY_SUMMARY -> "记忆总结"
        else -> PromptTask.fromKey(scene)?.label ?: scene
    }

    // 默认预设拆出来的就叫场景名；用户自己建的叫「原名·场景」
    private fun profileName(preset: PromptPreset, scene: String): String =
        if (preset.id == DEFAULT_PRESET_ID) sceneName(scene) else preset.displayName + "·" + sceneShort(scene)

    private fun items(modules: List<PromptModule>): List<PresetItemSeed> {
        val codes = HashSet<String>()
        return modules.mapIndexed { index, m ->
            val slot = m.slot
            var code = if (slot != null) slot.name else "custom_" + m.id.replace(Regex("\\s"), "_")
            if (!codes.add(code)) {
                code = code + "_" + index
                codes.add(code)
            }
            val history = m.history.takeLast(PresetLimits.KEEP_VERSIONS)
            val item = PresetItemEntity(
                presetId = 0,
                stableCode = code,
                displayName = m.name,
                promptTitle = m.sendTitle,
                contentSource = source(m),
                body = m.text,
                defaultBody = slot?.defaultText.orEmpty(),
                enabled = m.enabled,
                sortOrder = (index + 1).toLong() * PresetLimits.SORT_GAP,
                itemTag = tag(m),
                taskLimit = if (m.task == null) "[]" else JSONArray().put(m.task).toString(),
                version = history.size + 1,
                deletable = slot == null,
            )
            PresetItemSeed(item, history)
        }
    }

    private fun source(m: PromptModule): Int {
        val slot = m.slot
        return when {
            slot != null && slot.rawBlock -> PresetItemSource.WORLDBOOK_SLOT
            slot != null && slot.reads -> PresetItemSource.DYNAMIC_READ
            m.task != null -> PresetItemSource.TASK_TEMPLATE
            else -> PresetItemSource.FIXED_TEXT
        }
    }

    private fun tag(m: PromptModule): Int {
        val slot = m.slot
        return when {
            slot == null -> PresetItemTag.CUSTOM
            slot.rawBlock -> PresetItemTag.WORLDBOOK
            slot.reads -> PresetItemTag.READ
            slot.task != null -> PresetItemTag.TASK
            else -> PresetItemTag.GENERAL
        }
    }
}
