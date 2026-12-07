package com.island.phone.ai.preset.official

import com.island.phone.ai.prompt.BANNED_GENERAL_TEXT
import com.island.phone.ai.prompt.HARMONY_GENERAL_TEXT
import com.island.phone.ai.prompt.MEET_TIME_TEXT
import com.island.phone.ai.prompt.PromptSlot
import com.island.phone.ai.prompt.SUMMARY_CHARACTER_TEXT
import com.island.phone.ai.prompt.SUMMARY_USER_TEXT
import com.island.phone.ai.prompt.SYSTEM_CORE_GENERAL_TEXT
import com.island.phone.ai.prompt.WORLD_SETTING_GENERAL_TEXT
import com.island.phone.data.db.preset.PresetScene
import org.json.JSONArray

// 表里的五个「场景」：聊天（私聊、群聊、主动发消息）、相遇、梦境文游、番外小剧场、总结（三种记忆总结）。
// 官方预设有四套：聊天预设管聊天，相遇预设管相遇，栖迟预设同时管梦境和小剧场，记忆总结工具管总结
internal enum class SceneCol { CHAT, MEET, DREAM, THEATER, SUMMARY }

// 一个条目在某套预设里的「专属版本」：名字、发给模型的标题、正文，没写的就用条目自己原来的
internal class SlotVariant(
    val label: String? = null,
    val title: String? = null,
    val body: String,
)

// 通用条目分场景表（P4-9）：哪个通用条目只适配哪些场景，只在这一处定。
// 官方预设的清单、限定任务、专属版本都从这里来；改分法只改这一个文件。
// 读取那一侧的对应关系在 ai/context/ContextScenes
internal object OfficialSceneTable {

    // 从世界设定里拆出来的「手机与渠道」，只有聊天预设有。不是 PromptSlot 里的条目，单独写在这里
    const val PHONE_CHANNEL_CODE = "A13"
    const val PHONE_CHANNEL_NAME = "手机与渠道"
    const val PHONE_CHANNEL_TITLE = "{{char}}的手机"

    private val CHAT = setOf(SceneCol.CHAT)
    private val CHAT_MEET = setOf(SceneCol.CHAT, SceneCol.MEET)
    private val CHAT_MEET_DREAM = setOf(SceneCol.CHAT, SceneCol.MEET, SceneCol.DREAM)
    private val NARRATIVE = setOf(SceneCol.CHAT, SceneCol.MEET, SceneCol.DREAM, SceneCol.THEATER)
    private val ALL = NARRATIVE + SceneCol.SUMMARY

    // 没有写任务的通用条目，每个对应哪些场景。表里没有的条目（任务指令）不归这里管，按它们自己的任务走
    private val TABLE: Map<PromptSlot, Set<SceneCol>> = mapOf(
        PromptSlot.WORLD_TOP to ALL,
        PromptSlot.WORLD_SETTING to NARRATIVE,
        PromptSlot.SYSTEM_CORE to CHAT_MEET_DREAM,
        PromptSlot.REALNESS to CHAT,
        PromptSlot.CHAT_HABIT to CHAT,
        PromptSlot.STYLE to CHAT,
        PromptSlot.BANNED to NARRATIVE,
        PromptSlot.HARMONY to NARRATIVE,
        PromptSlot.MODEL_TUNE to NARRATIVE,
        PromptSlot.WORLD_BEFORE to NARRATIVE,
        PromptSlot.CHARACTER to ALL,
        PromptSlot.USER to ALL,
        PromptSlot.MEMORY to CHAT_MEET_DREAM,
        PromptSlot.WORLD_MIDDLE to NARRATIVE,
        PromptSlot.STATE to CHAT,
        PromptSlot.TIME to CHAT_MEET,
        PromptSlot.DRIVE to CHAT_MEET,
        PromptSlot.LINKS to CHAT_MEET,
        PromptSlot.PLANS to CHAT_MEET,
        PromptSlot.WORLD_AFTER to NARRATIVE,
    )

    // 一套预设管哪几个场景
    fun columnsOf(presetScene: String): Set<SceneCol> = when (presetScene) {
        PresetScene.CHAT -> setOf(SceneCol.CHAT)
        PresetScene.MEET -> setOf(SceneCol.MEET)
        PresetScene.DREAM -> setOf(SceneCol.DREAM, SceneCol.THEATER)
        PresetScene.MEMORY_SUMMARY -> setOf(SceneCol.SUMMARY)
        else -> emptySet()
    }

    fun scenesOf(slot: PromptSlot): Set<SceneCol> = TABLE[slot] ?: emptySet()

    // 这套预设里要不要放这个通用条目
    fun appliesTo(slot: PromptSlot, presetScene: String): Boolean {
        val mine = columnsOf(presetScene)
        return scenesOf(slot).any { it in mine }
    }

    // 这个通用条目在这套预设里限定在哪些任务：空表示这套预设的所有任务都用。
    // 只有栖迟预设会分：梦境和小剧场都用的是空，只有一边用的限定在那一边的任务里
    fun taskLimitOf(slot: PromptSlot, presetScene: String): List<String> {
        if (presetScene != PresetScene.DREAM) return emptyList()
        val scenes = scenesOf(slot)
        val dream = SceneCol.DREAM in scenes
        val theater = SceneCol.THEATER in scenes
        return when {
            dream && theater -> emptyList()
            dream -> listOf("dream")
            theater -> listOf("dream_theater")
            else -> emptyList()
        }
    }

    fun taskLimitJson(tasks: List<String>): String {
        val array = JSONArray()
        tasks.forEach { array.put(it) }
        return array.toString()
    }

    // 某个条目在某套预设里的专属版本，没有就用条目原来的。聊天预设里除世界设定外都用原来的
    fun variantOf(slot: PromptSlot, presetScene: String): SlotVariant? {
        if (slot == PromptSlot.WORLD_SETTING && presetScene in NARRATIVE_PRESETS) {
            return SlotVariant(body = WORLD_SETTING_GENERAL_TEXT)
        }
        return when (presetScene) {
            PresetScene.MEET, PresetScene.DREAM -> when (slot) {
                PromptSlot.SYSTEM_CORE -> SlotVariant(body = SYSTEM_CORE_GENERAL_TEXT)
                PromptSlot.BANNED -> SlotVariant(body = BANNED_GENERAL_TEXT)
                PromptSlot.HARMONY -> SlotVariant(body = HARMONY_GENERAL_TEXT)
                PromptSlot.TIME ->
                    if (presetScene == PresetScene.MEET) SlotVariant(label = "时间", title = "现在", body = MEET_TIME_TEXT) else null
                else -> null
            }
            PresetScene.MEMORY_SUMMARY -> when (slot) {
                PromptSlot.CHARACTER -> SlotVariant(body = SUMMARY_CHARACTER_TEXT)
                PromptSlot.USER -> SlotVariant(body = SUMMARY_USER_TEXT)
                else -> null
            }
            else -> null
        }
    }

    private val NARRATIVE_PRESETS = setOf(PresetScene.CHAT, PresetScene.MEET, PresetScene.DREAM)
}
