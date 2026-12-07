package com.island.phone.ai.preset.official

import com.island.phone.ai.prompt.SUMMARY_CHAT_TEXT
import com.island.phone.ai.prompt.SUMMARY_DREAM_TEXT
import com.island.phone.ai.prompt.SUMMARY_MEET_TEXT
import com.island.phone.data.db.preset.PresetItemSeed
import com.island.phone.data.db.preset.PresetLimits
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetSeed
import org.json.JSONArray

// 「记忆总结工具」的官方预设：「世界书·最高」「当前角色资料」「用户资料」三个所有总结共用的条目，加三组互相独立的总结任务条目。
// 三组各管各的：聊天总结 C37、相遇总结 C27、梦境总结 C36，每个条目限定在自己的总结任务里，改其中一组不影响另外两组。
// 这类工具任务的世界书只开放「最高」，所以这套预设里没有前、中、后的位置条目。
// 角色资料、用户资料用总结专用的说明（只用来认人，不用来添加记录里没有的事），三组总结都读。
// 三组的正文在 PromptTextsSummary（定稿在 06、04、05 三份文档里），输出格式都写在各自条目里。
// 每个角色自己的「自定义总结要求」不在这套预设里，由屿年的记忆设置按角色和任务分别保存
object MemorySummaryPresetOfficial {

    const val NAME = "记忆总结工具"

    const val TASK_CHAT = "chat_summary"
    const val TASK_MEET = "encounter_summary"
    const val TASK_DREAM = "dream_summary"

    const val CODE_WORLD = "A1"
    const val CODE_CHARACTER = "A11"
    const val CODE_USER = "A12"
    const val CODE_CHAT = "C37"
    const val CODE_MEET = "C27"
    const val CODE_DREAM = "C36"

    private fun limitOf(task: String): String = JSONArray().put(task).toString()

    // 官方记忆总结预设：按顺序排好的条目，每条的编号都是定稿编号
    fun seed(now: Long = 0L): PresetSeed? {
        val base = OfficialSeedBuilder.build(PresetScene.MEMORY_SUMMARY, NAME, OfficialSeedBuilder.summarySlots(), now)
        val world = base.items.firstOrNull { it.item.stableCode == CODE_WORLD } ?: return null
        val character = base.items.firstOrNull { it.item.stableCode == CODE_CHARACTER } ?: return null
        val user = base.items.firstOrNull { it.item.stableCode == CODE_USER } ?: return null
        val meet = base.items.firstOrNull { it.item.stableCode == CODE_MEET } ?: return null
        val dream = base.items.firstOrNull { it.item.stableCode == CODE_DREAM } ?: return null
        val chat = PresetItemSeed(
            meet.item.copy(
                stableCode = CODE_CHAT,
                displayName = "聊天记忆总结",
                body = SUMMARY_CHAT_TEXT,
                defaultBody = SUMMARY_CHAT_TEXT,
                taskLimit = limitOf(TASK_CHAT),
                version = 1,
            ),
        )
        val ordered = listOf(
            world,
            character,
            user,
            chat,
            meet.copy(item = meet.item.copy(body = SUMMARY_MEET_TEXT, defaultBody = SUMMARY_MEET_TEXT), history = emptyList()),
            dream.copy(item = dream.item.copy(body = SUMMARY_DREAM_TEXT, defaultBody = SUMMARY_DREAM_TEXT), history = emptyList()),
        ).mapIndexed { index, itemSeed ->
            itemSeed.copy(item = itemSeed.item.copy(sortOrder = (index + 1).toLong() * PresetLimits.SORT_GAP))
        }
        return base.copy(items = ordered)
    }
}
