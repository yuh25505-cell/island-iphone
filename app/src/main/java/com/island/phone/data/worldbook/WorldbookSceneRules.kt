package com.island.phone.data.worldbook

import com.island.phone.data.db.preset.MountOwner
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetWorldbookSlot

// 世界书能挂在哪些位置：聊天、相遇、栖迟四个位置都能挂，也能分角色；记忆总结这类工具场景只有「最高」，只有通用。
// 群聊不单独挂书，读各成员自己的挂载
object WorldbookSceneRules {
    private val narrative = setOf(PresetScene.CHAT, PresetScene.MEET, PresetScene.DREAM)

    fun isNarrative(scene: String): Boolean = scene in narrative

    fun slotsOf(scene: String): List<Int> =
        if (isNarrative(scene)) {
            listOf(
                PresetWorldbookSlot.HIGHEST,
                PresetWorldbookSlot.BEFORE,
                PresetWorldbookSlot.MIDDLE,
                PresetWorldbookSlot.AFTER,
            )
        } else {
            listOf(PresetWorldbookSlot.HIGHEST)
        }

    fun allows(scene: String, ownerType: Int, slot: Int): Boolean =
        ownerType != MountOwner.GROUP &&
            slot in slotsOf(scene) &&
            (ownerType == MountOwner.SCENE || isNarrative(scene))
}
