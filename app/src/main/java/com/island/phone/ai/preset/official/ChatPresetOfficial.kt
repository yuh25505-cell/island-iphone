package com.island.phone.ai.preset.official

import com.island.phone.ai.prompt.PromptDefaults
import com.island.phone.ai.prompt.PromptSlot
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetSeed
import com.island.phone.data.preset.OldPresetConverter

// 聊天场景的官方预设：通用条目 A1 到 A12、读取条目 B1 到 B8、聊天任务条目（私聊、群聊、主动发消息）。
// 条目正文取自代码里已经和定稿文档对齐的那一份（PromptTexts*），这里只负责两件事：
// 1. 官方的条目清单和默认顺序（就是定稿里从上到下的顺序）
// 2. 每个条目的稳定编号用定稿编号（A1 到 A12、B1 到 B8、C1 到 C14），不再用旧的条目名
// 页面上不显示这些字母，它们只用来认条目、迁移旧数据
object ChatPresetOfficial {

    const val NAME = "聊天预设"

    // 旧代码里通用条目的 A 编号和定稿对不上（比如旧的 A7 是岛屿机世界设定，定稿里它是 A2），所以通用条目按定稿换编号；
    // 读取条目 B1 到 B8 和任务条目 C1 到 C14 的旧编号本来就和定稿一致，直接沿用
    private val GENERAL_CODES: Map<PromptSlot, String> = mapOf(
        PromptSlot.WORLD_TOP to "A1",
        PromptSlot.WORLD_SETTING to "A2",
        PromptSlot.SYSTEM_CORE to "A3",
        PromptSlot.REALNESS to "A4",
        PromptSlot.CHAT_HABIT to "A5",
        PromptSlot.STYLE to "A6",
        PromptSlot.BANNED to "A7",
        PromptSlot.HARMONY to "A8",
        PromptSlot.MODEL_TUNE to "A9",
        PromptSlot.WORLD_BEFORE to "A10",
        PromptSlot.CHARACTER to "A11",
        PromptSlot.USER to "A12",
    )

    // 一个内置条目在聊天预设里的定稿编号
    fun codeOf(slot: PromptSlot): String = GENERAL_CODES[slot] ?: slot.key

    // 定稿编号 → 旧版条目名（旧预设迁移出来的条目用的是条目名）。恢复默认时靠它把旧编号认出来并换成新编号
    val legacyCodes: Map<String, String> by lazy {
        PromptSlot.values().associate { codeOf(it) to it.name }
    }

    // 官方聊天预设：按定稿顺序排好的条目，每条的编号都是定稿编号
    fun seed(now: Long = 0L): PresetSeed? {
        val base = OldPresetConverter
            .convert(listOf(PromptDefaults.preset()), null, null, now)
            .firstOrNull { it.profile.scene == PresetScene.CHAT }
            ?: return null
        val bySlotName = PromptSlot.values().associateBy { it.name }
        val items = base.items.map { itemSeed ->
            val slot = bySlotName[itemSeed.item.stableCode]
            if (slot == null) itemSeed else itemSeed.copy(item = itemSeed.item.copy(stableCode = codeOf(slot)))
        }
        return base.copy(profile = base.profile.copy(name = NAME), items = items)
    }
}
