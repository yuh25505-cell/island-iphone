package com.island.phone.ai.preset.official

import com.island.phone.ai.context.ContextScenes
import com.island.phone.ai.prompt.PromptDefaults
import com.island.phone.ai.prompt.PromptSlot
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetSeed
import com.island.phone.data.preset.OldPresetConverter
import org.json.JSONArray

// 栖迟场景的官方预设：通用条目 A1 到 A12、读取条目 B1 到 B8、栖迟的任务条目 C28 到 C35。
// 条目正文取自 PromptTextsDream（定稿在 docs/预设提示词/05_栖迟预设.md），这里只负责两件事：
// 1. 官方的条目清单和默认顺序（就是定稿里从上到下的顺序）：梦境文游 C28 到 C33，if 线番外 C34，番外小剧场 C35
// 2. 每个条目的稳定编号用定稿编号，不再用旧的条目名；通用条目的编号和聊天预设完全一样
// 梦境记忆总结（C36）不在这套预设里，它属于「记忆总结工具」预设（P4-7）
object DreamPresetOfficial {

    const val NAME = "栖迟预设"

    // 定稿编号 → 旧版条目名（旧预设迁移出来的条目用的是条目名）。恢复默认时靠它把旧编号认出来并换成新编号
    val legacyCodes: Map<String, String> get() = ChatPresetOfficial.legacyCodes

    // 官方栖迟预设：按定稿顺序排好的条目，每条的编号都是定稿编号
    fun seed(now: Long = 0L): PresetSeed? {
        val base = OldPresetConverter
            .convert(listOf(PromptDefaults.preset()), null, null, now)
            .firstOrNull { it.profile.scene == PresetScene.DREAM }
            ?: return null
        val bySlotName = PromptSlot.values().associateBy { it.name }
        val items = base.items.map { itemSeed ->
            val slot = bySlotName[itemSeed.item.stableCode]
            if (slot == null) itemSeed else itemSeed.copy(item = itemSeed.item.copy(stableCode = ChatPresetOfficial.codeOf(slot)))
        }
        return base.copy(profile = base.profile.copy(name = NAME), items = items)
    }

    // 这个条目「永不写记忆」吗：限定在番外小剧场任务里的条目都算。
    // 标记跟着任务走，不单独存一列：用户不会改丢，也不用升数据库版本。P6 写入管线收到这个标记就拒收
    fun neverWritesMemory(item: PresetItemEntity): Boolean = try {
        val tasks = JSONArray(item.taskLimit)
        (0 until tasks.length()).any { ContextScenes.neverWritesMemory(tasks.getString(it)) }
    } catch (e: Exception) {
        false
    }
}
