package com.island.phone.ai.preset.official

import com.island.phone.ai.prompt.PromptSlot
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetItemSource
import com.island.phone.data.db.preset.PresetItemTag
import com.island.phone.data.db.preset.PresetItemSeed
import com.island.phone.data.db.preset.PresetLimits
import com.island.phone.data.db.preset.PresetProfileEntity
import com.island.phone.data.db.preset.PresetSeed
import org.json.JSONArray

// 直接按条目清单建一套官方预设，不再绕旧版「一套预设装所有场景」那一层。
// 条目的默认顺序就是 PromptSlot 里从上到下的顺序；稳定编号用定稿编号（ChatPresetOfficial.codeOf）。
// 官方预设一律是官方、使用中、条目不能删（只能关开关）
internal object OfficialSeedBuilder {

    // 每个场景包含哪些条目：没写任务的通用条目每个叙事场景都拿一份，写了任务的只去自己的场景
    // 栖迟只有两个玩法：梦境文游、番外小剧场（if 线就是番外小剧场，已合并）
    private val CHAT_TASKS = setOf("chat", "group", "chat_active")
    private val MEET_TASKS = setOf("encounter")
    private val DREAM_TASKS = setOf("dream", "dream_theater")
    private val SUMMARY_TASKS = setOf("encounter_summary", "dream_summary")

    fun chatSlots(): List<PromptSlot> = slotsOf(CHAT_TASKS)

    fun meetSlots(): List<PromptSlot> = slotsOf(MEET_TASKS)

    fun dreamSlots(): List<PromptSlot> = slotsOf(DREAM_TASKS)

    // 记忆总结工具：只拿「世界书·最高」和相遇、梦境两个总结条目；聊天总结条目由 MemorySummaryPresetOfficial 另外补上。模型微调不带
    fun summarySlots(): List<PromptSlot> =
        PromptSlot.values().filter { it == PromptSlot.WORLD_TOP || it.task in SUMMARY_TASKS }

    private fun slotsOf(tasks: Set<String>): List<PromptSlot> =
        PromptSlot.values().filter { it.task == null || it.task in tasks }

    fun build(scene: String, name: String, slots: List<PromptSlot>, now: Long): PresetSeed {
        val profile = PresetProfileEntity(
            scene = scene,
            name = name,
            official = true,
            inUse = true,
            version = 1,
            createdAt = now,
            updatedAt = now,
        )
        val items = slots.mapIndexed { index, slot ->
            PresetItemSeed(
                PresetItemEntity(
                    presetId = 0,
                    stableCode = ChatPresetOfficial.codeOf(slot),
                    displayName = slot.label,
                    promptTitle = if (slot.rawBlock) "" else slot.modelTitle,
                    contentSource = sourceOf(slot),
                    body = slot.defaultText,
                    defaultBody = slot.defaultText,
                    enabled = slot.defaultEnabled,
                    sortOrder = (index + 1).toLong() * PresetLimits.SORT_GAP,
                    itemTag = tagOf(slot),
                    taskLimit = if (slot.task == null) "[]" else JSONArray().put(slot.task).toString(),
                    version = 1,
                    deletable = false,
                ),
            )
        }
        return PresetSeed(profile, items)
    }

    private fun sourceOf(slot: PromptSlot): Int = when {
        slot.rawBlock -> PresetItemSource.WORLDBOOK_SLOT
        slot.reads -> PresetItemSource.DYNAMIC_READ
        slot.task != null -> PresetItemSource.TASK_TEMPLATE
        else -> PresetItemSource.FIXED_TEXT
    }

    private fun tagOf(slot: PromptSlot): Int = when {
        slot.rawBlock -> PresetItemTag.WORLDBOOK
        slot.reads -> PresetItemTag.READ
        slot.task != null -> PresetItemTag.TASK
        else -> PresetItemTag.GENERAL
    }
}
