package com.island.phone.data.worldbook

import androidx.room.withTransaction
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.MountOwner
import com.island.phone.data.db.preset.WorldbookMountEntity

// 世界书挂载的读写入口：挂在哪个场景、哪个对象、哪个位置。和预设无关。
// 保存时校验位置和对象是否允许，同一场景、对象、位置里同一本书只能挂一次
class WorldbookMountRepository(private val db: IslandDatabase) {
    private val dao get() = db.presetDao()

    suspend fun mounts(scene: String, ownerType: Int, ownerId: Long, slot: Int): List<WorldbookMountEntity> =
        dao.mountsOfSlot(scene, ownerType, owner(ownerType, ownerId), slot)

    suspend fun mountsOfBook(bookId: Long): List<WorldbookMountEntity> = dao.mountsOfWorldbook(bookId)

    suspend fun add(scene: String, ownerType: Int, ownerId: Long, slot: Int, bookId: Long): Boolean {
        if (!WorldbookSceneRules.allows(scene, ownerType, slot)) return false
        val ownerKey = owner(ownerType, ownerId)
        return db.withTransaction {
            if (db.worldbookDao().bookById(bookId) == null) return@withTransaction false
            val list = dao.mountsOfSlot(scene, ownerType, ownerKey, slot)
            if (list.any { it.worldbookId == bookId }) return@withTransaction false
            val next = (list.maxOfOrNull { it.sortNo } ?: -1) + 1
            dao.insertMount(
                WorldbookMountEntity(
                    scene = scene,
                    ownerType = ownerType,
                    ownerId = ownerKey,
                    slot = slot,
                    worldbookId = bookId,
                    enabled = true,
                    sortNo = next,
                ),
            )
            true
        }
    }

    suspend fun setEnabled(mount: WorldbookMountEntity, enabled: Boolean) {
        dao.updateMount(mount.copy(enabled = enabled))
    }

    suspend fun remove(mountId: Long) {
        dao.deleteMount(mountId)
    }

    // 同一个位置里换顺序。newIndex 是拿掉这一条之后，它应该排在第几个（从 0 开始）
    suspend fun move(scene: String, ownerType: Int, ownerId: Long, slot: Int, mountId: Long, newIndex: Int) {
        val ownerKey = owner(ownerType, ownerId)
        db.withTransaction {
            val list = dao.mountsOfSlot(scene, ownerType, ownerKey, slot)
            val target = list.firstOrNull { it.id == mountId } ?: return@withTransaction
            val rest = list.filter { it.id != mountId }.toMutableList()
            rest.add(newIndex.coerceIn(0, rest.size), target)
            rest.forEachIndexed { index, mount ->
                if (mount.sortNo != index) dao.updateMount(mount.copy(sortNo = index))
            }
        }
    }

    private fun owner(ownerType: Int, ownerId: Long): Long = if (ownerType == MountOwner.SCENE) 0L else ownerId
}
