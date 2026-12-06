package com.island.phone.data.worldbook

import androidx.room.withTransaction
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.MountOwner
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetWorldbookSlot
import com.island.phone.data.db.preset.WorldbookMountEntity

// 挂载页里能选的场景，以及每个场景有没有角色可选、能挂哪些位置。
// 聊天、相遇、栖迟是叙事场景：有「通用」和角色可选，四个位置都能挂；记忆总结和其余 App 只有「通用」，只能挂「最高」
object MountScenes {
    const val CALENDAR = "calendar"
    const val YEARBOOK = "yearbook"
    const val MOMENTS = "moments"
    const val FORUM = "forum"
    const val NOVEL = "novel"
    const val COUPLE = "couple"
    const val ALBUM = "album"
    const val CHECK = "check"
    const val MUSIC = "music"

    val listed: List<String> = listOf(
        PresetScene.CHAT,
        PresetScene.MEET,
        PresetScene.DREAM,
        PresetScene.MEMORY_SUMMARY,
        CALENDAR,
        YEARBOOK,
        MOMENTS,
        FORUM,
        NOVEL,
        COUPLE,
        ALBUM,
        CHECK,
        MUSIC,
    )

    fun label(scene: String): String = when (scene) {
        PresetScene.CHAT -> "聊天"
        PresetScene.MEET -> "相遇"
        PresetScene.DREAM -> "栖迟"
        PresetScene.MEMORY_SUMMARY -> "记忆总结"
        CALENDAR -> "日历"
        YEARBOOK -> "屿年"
        MOMENTS -> "朋友圈"
        FORUM -> "论坛"
        NOVEL -> "文学城"
        COUPLE -> "情侣空间"
        ALBUM -> "相册"
        CHECK -> "查岗"
        MUSIC -> "音乐"
        else -> scene
    }

    fun hasOwners(scene: String): Boolean =
        scene == PresetScene.CHAT || scene == PresetScene.MEET || scene == PresetScene.DREAM

    fun slotsOf(scene: String): List<Int> = if (hasOwners(scene)) {
        listOf(
            PresetWorldbookSlot.HIGHEST,
            PresetWorldbookSlot.BEFORE,
            PresetWorldbookSlot.MIDDLE,
            PresetWorldbookSlot.AFTER,
        )
    } else {
        listOf(PresetWorldbookSlot.HIGHEST)
    }

    fun slotLabel(slot: Int): String = when (slot) {
        PresetWorldbookSlot.HIGHEST -> "最高"
        PresetWorldbookSlot.BEFORE -> "前"
        PresetWorldbookSlot.MIDDLE -> "中"
        else -> "后"
    }
}

// 世界书挂载的读写入口：挂在哪个场景、哪个对象（通用或某个角色）、哪个位置。和预设没有关系。
// 保存时校验：这个场景不能挂的位置、没有角色可选的场景里选了角色，一律拒绝；同一位置里同一本书只能挂一次
class WorldbookMountRepository(private val db: IslandDatabase) {
    private val dao get() = db.presetDao()

    suspend fun mounts(scene: String, ownerType: Int, ownerId: Long): List<WorldbookMountEntity> =
        dao.mountsOfOwner(scene, ownerType, if (ownerType == MountOwner.SCENE) 0L else ownerId)

    suspend fun ofBook(bookId: Long): List<WorldbookMountEntity> = dao.mountsOfWorldbook(bookId)

    suspend fun add(scene: String, ownerType: Int, ownerId: Long, slot: Int, bookId: Long): Boolean {
        if (slot !in MountScenes.slotsOf(scene)) return false
        if (!MountScenes.hasOwners(scene) && ownerType != MountOwner.SCENE) return false
        val owner = if (ownerType == MountOwner.SCENE) 0L else ownerId
        return try {
            db.withTransaction {
                val list = dao.mountsOfSlot(scene, ownerType, owner, slot)
                if (list.any { it.worldbookId == bookId }) {
                    false
                } else {
                    val next = (list.maxOfOrNull { it.sortNo } ?: 0) + 1
                    dao.insertMount(
                        WorldbookMountEntity(
                            scene = scene,
                            ownerType = ownerType,
                            ownerId = owner,
                            slot = slot,
                            worldbookId = bookId,
                            enabled = true,
                            sortNo = next,
                        ),
                    )
                    true
                }
            }
        } catch (e: Exception) {
            false
        }
    }

    suspend fun setEnabled(mount: WorldbookMountEntity, enabled: Boolean) {
        dao.updateMount(mount.copy(enabled = enabled))
    }

    suspend fun remove(id: Long) = dao.deleteMount(id)

    // 在同一个位置里上移（delta 为 -1）或下移（delta 为 1）
    suspend fun move(mount: WorldbookMountEntity, delta: Int) {
        db.withTransaction {
            val list = dao.mountsOfSlot(mount.scene, mount.ownerType, mount.ownerId, mount.slot).toMutableList()
            val from = list.indexOfFirst { it.id == mount.id }
            val to = from + delta
            if (from >= 0 && to in list.indices) {
                list.add(to, list.removeAt(from))
                list.forEachIndexed { i, m -> if (m.sortNo != i + 1) dao.updateMount(m.copy(sortNo = i + 1)) }
            }
        }
    }
}
