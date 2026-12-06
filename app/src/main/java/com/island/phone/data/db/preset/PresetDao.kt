package com.island.phone.data.db.preset

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update

// 预设、条目、历史正文、世界书挂载、发送快照的存取。
// 创建、复制、删除、拖动、保存历史都在同一个事务里把相关的表一起处理。
// 世界书挂载和预设互不相干：复制预设、删除预设都不碰挂载。
@Dao
abstract class PresetDao {

    // ---------- 预设 ----------

    @Insert
    protected abstract suspend fun insertProfile(profile: PresetProfileEntity): Long

    @Update
    abstract suspend fun updateProfile(profile: PresetProfileEntity)

    @Query("SELECT * FROM preset_profiles WHERE id = :id")
    abstract suspend fun profileById(id: Long): PresetProfileEntity?

    @Query("SELECT * FROM preset_profiles WHERE scene = :scene ORDER BY id ASC")
    abstract suspend fun profilesOfScene(scene: String): List<PresetProfileEntity>

    @Query("SELECT * FROM preset_profiles ORDER BY scene ASC, id ASC")
    abstract suspend fun allProfiles(): List<PresetProfileEntity>

    @Query("SELECT * FROM preset_profiles WHERE scene = :scene AND inUse = 1 LIMIT 1")
    abstract suspend fun inUseOfScene(scene: String): PresetProfileEntity?

    @Query("UPDATE preset_profiles SET inUse = 0 WHERE scene = :scene")
    protected abstract suspend fun clearInUse(scene: String)

    @Query("UPDATE preset_profiles SET inUse = 1 WHERE id = :id")
    protected abstract suspend fun markInUse(id: Long)

    // 新建一套预设并写入它的条目。条目里的预设编号和 ID 由这里补上
    @Transaction
    open suspend fun createProfile(profile: PresetProfileEntity, items: List<PresetItemEntity>): Long {
        val id = insertProfile(profile.copy(id = 0))
        items.forEach { insertItem(it.copy(id = 0, presetId = id)) }
        return id
    }

    // 整批写入若干套预设（连条目和历史正文），在同一个事务里，要么全成功要么什么都不改。
    // 开机写入官方预设、导入预设文件都走这里
    @Transaction
    open suspend fun writeAll(seeds: List<PresetSeed>, now: Long) {
        seeds.forEach { seed ->
            val presetId = insertProfile(seed.profile.copy(id = 0))
            seed.items.forEach { itemSeed ->
                val itemId = insertItem(itemSeed.item.copy(id = 0, presetId = presetId))
                itemSeed.history.forEachIndexed { index, body ->
                    insertVersion(
                        PresetItemVersionEntity(
                            itemId = itemId,
                            versionNo = index + 1,
                            body = body,
                            savedAt = now,
                        ),
                    )
                }
            }
        }
    }

    // 复制一套预设：只复制条目（包括最高、前、中、后四个世界书位置条目），不复制世界书挂载，也不复制历史正文。复制出来的不是官方、不在使用中
    @Transaction
    open suspend fun copyProfile(sourceId: Long, newName: String, now: Long): Long? {
        val source = profileById(sourceId) ?: return null
        val newId = insertProfile(
            source.copy(
                id = 0,
                name = newName,
                official = false,
                inUse = false,
                version = 1,
                createdAt = now,
                updatedAt = now,
            ),
        )
        itemsOf(sourceId).forEach { insertItem(it.copy(id = 0, presetId = newId, version = 1)) }
        return newId
    }

    // 把一套预设设为这个场景正在使用的，同场景的其他预设同时取消「使用中」
    @Transaction
    open suspend fun setInUse(presetId: Long) {
        val profile = profileById(presetId) ?: return
        clearInUse(profile.scene)
        markInUse(presetId)
    }

    // 删除一套预设：条目、条目的历史正文一起删。世界书挂载不属于预设，不动
    @Transaction
    open suspend fun deleteProfile(presetId: Long) {
        deleteVersionsOfPreset(presetId)
        deleteItemsOfPreset(presetId)
        deleteProfileRow(presetId)
    }

    @Query("DELETE FROM preset_profiles WHERE id = :id")
    protected abstract suspend fun deleteProfileRow(id: Long)

    // ---------- 条目 ----------

    @Insert
    abstract suspend fun insertItem(item: PresetItemEntity): Long

    @Update
    abstract suspend fun updateItem(item: PresetItemEntity)

    @Query("SELECT * FROM preset_items WHERE id = :id")
    abstract suspend fun itemById(id: Long): PresetItemEntity?

    @Query("SELECT * FROM preset_items WHERE presetId = :presetId ORDER BY sortOrder ASC, id ASC")
    abstract suspend fun itemsOf(presetId: Long): List<PresetItemEntity>

    @Query("SELECT COUNT(*) FROM preset_items WHERE presetId = :presetId")
    abstract suspend fun countItems(presetId: Long): Int

    @Query("SELECT id, sortOrder FROM preset_items WHERE presetId = :presetId ORDER BY sortOrder ASC, id ASC")
    protected abstract suspend fun orderOf(presetId: Long): List<PresetItemOrder>

    @Query("SELECT MAX(sortOrder) FROM preset_items WHERE presetId = :presetId")
    protected abstract suspend fun maxSortOrder(presetId: Long): Long?

    @Query("UPDATE preset_items SET sortOrder = :sortOrder WHERE id = :id")
    protected abstract suspend fun setSortOrder(id: Long, sortOrder: Long)

    // 新增一个条目，放在这套预设的最后
    @Transaction
    open suspend fun appendItem(item: PresetItemEntity): Long {
        val next = (maxSortOrder(item.presetId) ?: 0L) + PresetLimits.SORT_GAP
        return insertItem(item.copy(id = 0, sortOrder = next))
    }

    // 拖动：把条目放到新的位置。newIndex 是拿掉这个条目之后，它应该排在第几个（从 0 开始）。
    // 只改被拖的那一条；两条之间放不下了，才把整套预设重新编号
    @Transaction
    open suspend fun moveItem(presetId: Long, itemId: Long, newIndex: Int) {
        val all = orderOf(presetId)
        if (all.none { it.id == itemId }) return
        val others = all.filter { it.id != itemId }
        val index = newIndex.coerceIn(0, others.size)
        val prev: Long? = if (index > 0) others[index - 1].sortOrder else null
        val next: Long? = if (index < others.size) others[index].sortOrder else null
        val value: Long? = if (prev == null && next == null) {
            PresetLimits.SORT_GAP
        } else if (prev == null) {
            next!! - PresetLimits.SORT_GAP
        } else if (next == null) {
            prev + PresetLimits.SORT_GAP
        } else if (next - prev >= 2) {
            prev + (next - prev) / 2
        } else {
            null
        }
        if (value != null) {
            setSortOrder(itemId, value)
            return
        }
        val ids = others.map { it.id }.toMutableList()
        ids.add(index, itemId)
        ids.forEachIndexed { i, id -> setSortOrder(id, (i + 1) * PresetLimits.SORT_GAP) }
    }

    // 修改一个条目，同时把修改前的正文存成历史（只留最近 5 个）。item 里的版本号要已经是新的
    @Transaction
    open suspend fun updateItemWithHistory(item: PresetItemEntity, oldBody: String, now: Long) {
        insertVersion(
            PresetItemVersionEntity(
                itemId = item.id,
                versionNo = item.version - 1,
                body = oldBody,
                savedAt = now,
            ),
        )
        trimVersions(item.id, PresetLimits.KEEP_VERSIONS)
        updateItem(item)
    }

    // 删除一个条目，连它的历史正文一起删
    @Transaction
    open suspend fun deleteItem(itemId: Long) {
        deleteVersionsOfItem(itemId)
        deleteItemRow(itemId)
    }

    @Query("DELETE FROM preset_items WHERE id = :id")
    protected abstract suspend fun deleteItemRow(id: Long)

    @Query("DELETE FROM preset_items WHERE presetId = :presetId")
    protected abstract suspend fun deleteItemsOfPreset(presetId: Long)

    // ---------- 历史正文 ----------

    @Insert
    protected abstract suspend fun insertVersion(version: PresetItemVersionEntity): Long

    @Query("SELECT * FROM preset_item_versions WHERE itemId = :itemId ORDER BY id DESC")
    abstract suspend fun versionsOf(itemId: Long): List<PresetItemVersionEntity>

    // 撤销时把用掉的那一条历史正文删掉，这样连续撤销能一步一步往回退
    @Query("DELETE FROM preset_item_versions WHERE id = :id")
    abstract suspend fun deleteVersion(id: Long)

    @Query(
        "DELETE FROM preset_item_versions WHERE itemId = :itemId AND id NOT IN " +
            "(SELECT id FROM preset_item_versions WHERE itemId = :itemId ORDER BY id DESC LIMIT :keep)",
    )
    protected abstract suspend fun trimVersions(itemId: Long, keep: Int)

    @Query("DELETE FROM preset_item_versions WHERE itemId = :itemId")
    protected abstract suspend fun deleteVersionsOfItem(itemId: Long)

    @Query(
        "DELETE FROM preset_item_versions WHERE itemId IN " +
            "(SELECT id FROM preset_items WHERE presetId = :presetId)",
    )
    protected abstract suspend fun deleteVersionsOfPreset(presetId: Long)

    // ---------- 世界书挂载 ----------

    @Insert
    abstract suspend fun insertMount(mount: WorldbookMountEntity): Long

    @Update
    abstract suspend fun updateMount(mount: WorldbookMountEntity)

    @Query("DELETE FROM worldbook_mounts WHERE id = :id")
    abstract suspend fun deleteMount(id: Long)

    // 某个场景里某个对象（通用 / 某角色 / 某群聊）挂的全部世界书
    @Query(
        "SELECT * FROM worldbook_mounts WHERE scene = :scene AND ownerType = :ownerType AND ownerId = :ownerId " +
            "ORDER BY slot ASC, sortNo ASC, id ASC",
    )
    abstract suspend fun mountsOfOwner(scene: String, ownerType: Int, ownerId: Long): List<WorldbookMountEntity>

    @Query(
        "SELECT * FROM worldbook_mounts WHERE scene = :scene AND ownerType = :ownerType AND ownerId = :ownerId " +
            "AND slot = :slot ORDER BY sortNo ASC, id ASC",
    )
    abstract suspend fun mountsOfSlot(scene: String, ownerType: Int, ownerId: Long, slot: Int): List<WorldbookMountEntity>

    // 一本世界书挂在了哪些地方，世界书 App 的「使用情况」用
    @Query("SELECT * FROM worldbook_mounts WHERE worldbookId = :worldbookId ORDER BY scene ASC, ownerType ASC, ownerId ASC, slot ASC, id ASC")
    abstract suspend fun mountsOfWorldbook(worldbookId: Long): List<WorldbookMountEntity>

    // 删除一个角色或群聊时，把它的挂载一起清掉（登记到角色删除清理登记处）
    @Query("DELETE FROM worldbook_mounts WHERE ownerType = :ownerType AND ownerId = :ownerId")
    abstract suspend fun deleteMountsOfOwner(ownerType: Int, ownerId: Long)

    // 世界书被删除时，把它的挂载一起清掉
    @Query("DELETE FROM worldbook_mounts WHERE worldbookId = :worldbookId")
    abstract suspend fun deleteMountsOfWorldbook(worldbookId: Long)

    // ---------- 发送快照 ----------

    @Insert
    protected abstract suspend fun insertSnapshot(snapshot: PromptSnapshotEntity): Long

    // 存一条快照，同时清掉太旧的，只留最近一批
    @Transaction
    open suspend fun saveSnapshot(snapshot: PromptSnapshotEntity): Long {
        val id = insertSnapshot(snapshot.copy(id = 0))
        trimSnapshots(PresetLimits.SNAPSHOT_KEEP)
        return id
    }

    @Query("SELECT * FROM prompt_snapshots ORDER BY id DESC LIMIT :limit")
    abstract suspend fun recentSnapshots(limit: Int): List<PromptSnapshotEntity>

    @Query("SELECT * FROM prompt_snapshots WHERE requestId = :requestId LIMIT 1")
    abstract suspend fun snapshotOf(requestId: String): PromptSnapshotEntity?

    @Query("DELETE FROM prompt_snapshots")
    abstract suspend fun clearSnapshots()

    @Query(
        "DELETE FROM prompt_snapshots WHERE id NOT IN " +
            "(SELECT id FROM prompt_snapshots ORDER BY id DESC LIMIT :keep)",
    )
    protected abstract suspend fun trimSnapshots(keep: Int)
}
