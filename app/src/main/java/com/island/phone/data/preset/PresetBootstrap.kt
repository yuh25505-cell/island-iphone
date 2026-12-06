package com.island.phone.data.preset

import androidx.room.withTransaction
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetSeed

// 每次启动检查一次预设（P4-8，取代旧的预设迁移）：
// 1. 预设表是空的（新装、清空数据之后）：把四套官方预设（聊天、相遇、栖迟、记忆总结工具）写进去，用定稿编号
// 2. 以前迁移留下的条目还用旧条目名当编号：换成定稿编号，正文、开关、顺序一个字不动
// 没有要做的事就什么都不改
class PresetBootstrap(
    private val db: IslandDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val officialOf: (String) -> PresetSeed? = { scene -> builtinOfficialSeed(scene) },
) {

    // 返回这次写入了几套预设、换了几个条目编号；没有要做的返回 0
    suspend fun run(): Int = db.withTransaction {
        val dao = db.presetDao()
        var changed = 0
        if (dao.allProfiles().isEmpty()) {
            val now = clock()
            val seeds = CORE_SCENES.mapNotNull { officialOf(it) }.map { seed ->
                seed.copy(profile = seed.profile.copy(createdAt = now, updatedAt = now))
            }
            db.presetMigrationDao().writeAll(seeds, now)
            changed += seeds.size
        }
        for (profile in dao.allProfiles()) {
            val legacy = legacyCodesOf(profile.scene)
            if (legacy.isEmpty()) continue
            val items = dao.itemsOf(profile.id)
            val have = items.map { it.stableCode }.toSet()
            for ((code, legacyName) in legacy) {
                if (code in have) continue
                val old = items.firstOrNull { it.stableCode == legacyName } ?: continue
                dao.updateItem(old.copy(stableCode = code))
                changed++
            }
        }
        changed
    }

    private companion object {
        val CORE_SCENES = listOf(
            PresetScene.CHAT,
            PresetScene.MEET,
            PresetScene.DREAM,
            PresetScene.MEMORY_SUMMARY,
        )
    }
}
