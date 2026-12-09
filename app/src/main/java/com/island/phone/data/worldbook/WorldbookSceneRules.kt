package com.island.phone.data.worldbook

import com.island.phone.data.db.preset.MountOwner
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetWorldbookSlot

// 世界书挂载规则。挂载只管「这个场景、这个对象用哪几本书」，不再分位置：位置是每个条目自己的设置。
// 挂载表里的 slot 一列还在，统一写 MOUNT_SLOT。
// 聊天、相遇、栖迟可以挂通用、角色、我的人设；记忆总结这类工具场景只能挂通用，并且只读条目位置是「最高」的。
// 群聊不单独挂书，读各成员自己的挂载
object WorldbookSceneRules {
    // 挂载记录里 slot 统一存这个数字
    const val MOUNT_SLOT = 0

    private val narrative = setOf(PresetScene.CHAT, PresetScene.MEET, PresetScene.DREAM)

    fun isNarrative(scene: String): Boolean = scene in narrative

    // 这个场景里条目可以读的位置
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
