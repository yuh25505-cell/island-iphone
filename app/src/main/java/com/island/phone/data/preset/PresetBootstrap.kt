package com.island.phone.data.preset

import androidx.room.withTransaction
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetSeed

// 每次启动检查一次预设：预设表是空的（新装、清空数据之后），就把四套官方预设（聊天、相遇、栖迟、记忆总结工具）写进去，用定稿编号。
// 现在软件只有开发者一个人用，没有旧格式的数据要照顾，所以不再有「旧条目名换编号」这一步。
// 表里已经有预设：先把已经取消的官方条目清掉（比如栖迟里已并入番外小剧场的 if 线 C34），
// 再让官方预设和它的副本跟上最新的分场景清单（PresetOfficialSync：保留顺序和开关，没改过的换新文字，补缺的、清掉不再属于该场景的）
class PresetBootstrap(
    private val db: IslandDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val officialOf: (String) -> PresetSeed? = { scene -> builtinOfficialSeed(scene) },
) {

    // 返回这次写入了几套预设；没有要做的返回 0
    suspend fun run(): Int = db.withTransaction {
        val dao = db.presetDao()
        if (dao.allProfiles().isNotEmpty()) {
            retireOldOfficialItems()
            PresetOfficialSync(db, officialOf, clock).run()
            return@withTransaction 0
        }
        val now = clock()
        val seeds = CORE_SCENES.mapNotNull { officialOf(it) }.map { seed ->
            seed.copy(profile = seed.profile.copy(createdAt = now, updatedAt = now))
        }
        dao.writeAll(seeds, now)
        seeds.size
    }

    // 已经取消的官方条目：每个场景的每套预设里都清掉。自己新增的条目编号以 custom_ 开头，不会被碰到
    private suspend fun retireOldOfficialItems() {
        val dao = db.presetDao()
        RETIRED_OFFICIAL_CODES.forEach { (scene, codes) ->
            dao.profilesOfScene(scene).forEach { profile ->
                dao.itemsOf(profile.id)
                    .filter { it.stableCode in codes }
                    .forEach { dao.deleteItem(it.id) }
            }
        }
    }

    private companion object {
        val CORE_SCENES = listOf(
            PresetScene.CHAT,
            PresetScene.MEET,
            PresetScene.DREAM,
            PresetScene.MEMORY_SUMMARY,
        )

        // 取消过的官方条目编号，编号以后不再使用。栖迟 C34 是原来的 if 线番外，已并入番外小剧场 C35
        val RETIRED_OFFICIAL_CODES: Map<String, Set<String>> = mapOf(
            PresetScene.DREAM to setOf("C34"),
        )
    }
}
