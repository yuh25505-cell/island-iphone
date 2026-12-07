package com.island.phone.ai.preset.official

import com.island.phone.ai.prompt.PHONE_CHANNEL_TEXT
import com.island.phone.ai.prompt.PromptSlot
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetItemSource
import com.island.phone.data.db.preset.PresetItemTag
import com.island.phone.data.db.preset.PresetItemSeed
import com.island.phone.data.db.preset.PresetLimits
import com.island.phone.data.db.preset.PresetProfileEntity
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetSeed
import org.json.JSONArray

// 直接按条目清单建一套官方预设，不再绕旧版「一套预设装所有场景」那一层。
// 条目的默认顺序就是 PromptSlot 里从上到下的顺序；稳定编号用定稿编号（ChatPresetOfficial.codeOf）。
// 通用条目放进哪套预设、限定在哪些任务、有没有专属版本，都由 OfficialSceneTable 这张表定（P4-9）；
// 任务条目只去自己的任务。官方预设一律是官方、使用中、条目不能删（只能关开关）
internal object OfficialSeedBuilder {

    // 栖迟只有两个玩法：梦境文游、番外小剧场（if 线就是番外小剧场，已合并）
    private val CHAT_TASKS = setOf("chat", "group", "chat_active")
    private val MEET_TASKS = setOf("encounter")
    private val DREAM_TASKS = setOf("dream", "dream_theater")
    private val SUMMARY_TASKS = setOf("encounter_summary", "dream_summary")

    fun chatSlots(): List<PromptSlot> = slotsOf(PresetScene.CHAT, CHAT_TASKS)

    fun meetSlots(): List<PromptSlot> = slotsOf(PresetScene.MEET, MEET_TASKS)

    fun dreamSlots(): List<PromptSlot> = slotsOf(PresetScene.DREAM, DREAM_TASKS)

    // 记忆总结工具：世界书·最高、角色资料、用户资料，加上相遇、梦境两个总结条目；聊天总结条目由 MemorySummaryPresetOfficial 另外补上。模型微调不带
    fun summarySlots(): List<PromptSlot> = slotsOf(PresetScene.MEMORY_SUMMARY, SUMMARY_TASKS)

    private fun slotsOf(scene: String, tasks: Set<String>): List<PromptSlot> =
        PromptSlot.values().filter { slot ->
            if (slot.task == null) OfficialSceneTable.appliesTo(slot, scene) else slot.task in tasks
        }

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
        val seeds = ArrayList<PresetItemSeed>()
        for (slot in slots) {
            seeds.add(PresetItemSeed(itemOf(scene, slot)))
            // 手机与渠道从世界设定里拆出来，只有聊天预设有，紧跟在世界设定后面
            if (slot == PromptSlot.WORLD_SETTING && scene == PresetScene.CHAT) {
                seeds.add(PresetItemSeed(phoneChannelItem()))
            }
        }
        val items = seeds.mapIndexed { index, seed ->
            seed.copy(item = seed.item.copy(sortOrder = (index + 1).toLong() * PresetLimits.SORT_GAP))
        }
        return PresetSeed(profile, items)
    }

    private fun itemOf(scene: String, slot: PromptSlot): PresetItemEntity {
        val variant = OfficialSceneTable.variantOf(slot, scene)
        val body = variant?.body ?: slot.defaultText
        return PresetItemEntity(
            presetId = 0,
            stableCode = ChatPresetOfficial.codeOf(slot),
            displayName = variant?.label ?: slot.label,
            promptTitle = if (slot.rawBlock) "" else (variant?.title ?: slot.modelTitle),
            contentSource = sourceOf(slot),
            body = body,
            defaultBody = body,
            enabled = slot.defaultEnabled,
            sortOrder = 0,
            itemTag = tagOf(slot),
            taskLimit = if (slot.task == null) {
                OfficialSceneTable.taskLimitJson(OfficialSceneTable.taskLimitOf(slot, scene))
            } else {
                JSONArray().put(slot.task).toString()
            },
            version = 1,
            deletable = false,
        )
    }

    private fun phoneChannelItem(): PresetItemEntity = PresetItemEntity(
        presetId = 0,
        stableCode = OfficialSceneTable.PHONE_CHANNEL_CODE,
        displayName = OfficialSceneTable.PHONE_CHANNEL_NAME,
        promptTitle = OfficialSceneTable.PHONE_CHANNEL_TITLE,
        contentSource = PresetItemSource.FIXED_TEXT,
        body = PHONE_CHANNEL_TEXT,
        defaultBody = PHONE_CHANNEL_TEXT,
        enabled = true,
        sortOrder = 0,
        itemTag = PresetItemTag.GENERAL,
        taskLimit = "[]",
        version = 1,
        deletable = false,
    )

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
