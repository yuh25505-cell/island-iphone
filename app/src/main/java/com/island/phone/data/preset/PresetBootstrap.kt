package com.island.phone.data.preset

import androidx.room.withTransaction
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetSeed

// 每次启动检查一次预设：预设表是空的（新装、清空数据之后），就把四套官方预设（聊天、相遇、栖迟、记忆总结工具）写进去，用定稿编号。
// 现在软件只有开发者一个人用，没有旧格式的数据要照顾，所以不再有「旧条目名换编号」这一步。
// 表里已经有预设就什么都不改
class PresetBootstrap(
    private val db: IslandDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val officialOf: (String) -> PresetSeed? = { scene -> builtinOfficialSeed(scene) },
) {

    // 返回这次写入了几套预设；没有要做的返回 0
    suspend fun run(): Int = db.withTransaction {
        val dao = db.presetDao()
        if (dao.allProfiles().isNotEmpty()) return@withTransaction 0
        val now = clock()
        val seeds = CORE_SCENES.mapNotNull { officialOf(it) }.map { seed ->
            seed.copy(profile = seed.profile.copy(createdAt = now, updatedAt = now))
        }
        db.presetMigrationDao().writeAll(seeds, now)
        seeds.size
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
