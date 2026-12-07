package com.island.phone.data.preset

import com.island.phone.ai.preset.official.ChatPresetOfficial
import com.island.phone.ai.prompt.PromptSlot
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetItemSource
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetSeed

// 让手机里已经装好的预设，跟上官方最新的分场景清单（P4-9）。每次启动检查一次，只处理「官方预设」和「官方预设的副本」，
// 从零自己新建、里面没有官方条目的预设一概不碰。规则：
// 1. 你已经调好的顺序和开关一律保留，只在原来的位置上补、删
// 2. 没改过正文的官方条目，换成新文字；改过正文的，保留你的文字，只把「恢复默认」要回到的那份换成新文字
// 3. 条目名字、标题：还是官方原来的叫法就跟着换，你自己改过的不动
// 4. 官方清单里新增的条目补进去，放在它前面那个官方条目的后面
// 5. 官方清单里已经没有的官方条目（不再属于这个场景）清掉；你自己新增的条目不动
// 跑第二遍什么都不会变
internal class PresetOfficialSync(
    private val db: IslandDatabase,
    private val officialOf: (String) -> PresetSeed?,
    private val clock: () -> Long,
) {

    // 返回这次整理了几套预设；没有要改的返回 0
    suspend fun run(): Int {
        val dao = db.presetDao()
        var tidied = 0
        for (scene in CORE_SCENES) {
            val official = officialOf(scene) ?: continue
            val codes = official.items.map { it.item.stableCode }.toSet()
            for (profile in dao.profilesOfScene(scene)) {
                val current = dao.itemsOf(profile.id)
                val fromOfficial = profile.official || current.any { isOfficialItem(it) && it.stableCode in codes }
                if (!fromOfficial) continue
                if (tidy(profile.id, official, codes)) {
                    touchPreset(db, profile.id, clock())
                    tidied++
                }
            }
        }
        return tidied
    }

    private suspend fun tidy(presetId: Long, official: PresetSeed, codes: Set<String>): Boolean {
        val dao = db.presetDao()
        var changed = false

        // 官方清单里已经没有的官方条目，清掉
        for (item in dao.itemsOf(presetId)) {
            if (isOfficialItem(item) && item.stableCode !in codes) {
                dao.deleteItem(item.id)
                changed = true
            }
        }

        // 已有的官方条目：没改过的换新文字，改过的保留
        val byCode = dao.itemsOf(presetId).associateBy { it.stableCode }
        for (seed in official.items) {
            val have = byCode[seed.item.stableCode] ?: continue
            if (!isOfficialItem(have)) continue
            val refreshed = refreshed(have, seed.item)
            if (refreshed != have) {
                dao.updateItem(refreshed)
                changed = true
            }
        }

        // 缺的官方条目补进去，放在它前面那个官方条目的后面；前面一个都没有就放最前面
        val ordered = dao.itemsOf(presetId).toMutableList()
        official.items.forEachIndexed { index, seed ->
            val code = seed.item.stableCode
            if (ordered.any { it.stableCode == code }) return@forEachIndexed
            val anchor = official.items.take(index)
                .map { it.item.stableCode }
                .lastOrNull { earlier -> ordered.any { it.stableCode == earlier } }
            val newId = dao.appendItem(seed.item.copy(id = 0, presetId = presetId, version = 1))
            val at = if (anchor == null) 0 else ordered.indexOfFirst { it.stableCode == anchor } + 1
            dao.moveItem(presetId, newId, at)
            ordered.add(at, seed.item.copy(id = newId, presetId = presetId))
            changed = true
        }
        return changed
    }

    private fun refreshed(have: PresetItemEntity, want: PresetItemEntity): PresetItemEntity {
        val generic = GENERIC_BY_CODE[have.stableCode]
        val worldbook = have.contentSource == PresetItemSource.WORLDBOOK_SLOT
        val untouched = have.body == have.defaultBody
        val body = if (worldbook || !untouched) have.body else want.body
        val name = if (generic != null && have.displayName == generic.label) want.displayName else have.displayName
        val title = if (generic != null && have.promptTitle == generic.modelTitle) want.promptTitle else have.promptTitle
        return have.copy(
            displayName = name,
            promptTitle = title,
            contentSource = want.contentSource,
            body = body,
            defaultBody = want.defaultBody,
            itemTag = want.itemTag,
            taskLimit = want.taskLimit,
            version = if (body != have.body) have.version + 1 else have.version,
        )
    }

    // 官方条目：不能删、编号不是自己新增的那种。自己新增的编号以 custom_ 开头
    private fun isOfficialItem(item: PresetItemEntity): Boolean =
        !item.deletable && !item.stableCode.startsWith(CUSTOM_PREFIX)

    private companion object {
        const val CUSTOM_PREFIX = "custom_"

        val CORE_SCENES = listOf(
            PresetScene.CHAT,
            PresetScene.MEET,
            PresetScene.DREAM,
            PresetScene.MEMORY_SUMMARY,
        )

        // 编号对应的原始条目，用来认「名字、标题是不是还是官方原来的叫法」
        val GENERIC_BY_CODE: Map<String, PromptSlot> =
            PromptSlot.values().associateBy { ChatPresetOfficial.codeOf(it) }
    }
}
