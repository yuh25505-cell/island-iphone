package com.island.phone.data.db.sticker

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface StickerDao {
    @Query("SELECT * FROM sticker_groups ORDER BY sortOrder, id")
    suspend fun groups(): List<StickerGroupEntity>

    // 名字已存在时返回 -1
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGroup(group: StickerGroupEntity): Long

    @Query("SELECT id FROM sticker_groups WHERE name = :name")
    suspend fun groupIdByName(name: String): Long?

    @Query("SELECT COALESCE(MAX(sortOrder), 0) FROM sticker_groups")
    suspend fun maxGroupOrder(): Int

    // 改名撞了别的分组的名字时什么都不改，返回 0
    @Query("UPDATE OR IGNORE sticker_groups SET name = :name WHERE id = :id")
    suspend fun renameGroup(id: Long, name: String): Int

    @Query("UPDATE sticker_groups SET sortOrder = :order WHERE id = :id")
    suspend fun setGroupOrder(id: Long, order: Int)

    @Query("DELETE FROM sticker_groups WHERE id = :id")
    suspend fun deleteGroup(id: Long)

    @Query("UPDATE stickers SET groupId = 0 WHERE groupId = :id")
    suspend fun ungroup(id: Long)

    @Query("SELECT * FROM stickers ORDER BY createdAt, id")
    suspend fun all(): List<StickerEntity>

    @Query("SELECT * FROM stickers WHERE id = :id")
    suspend fun byId(id: Long): StickerEntity?

    @Query("SELECT * FROM stickers WHERE name = :name LIMIT 1")
    suspend fun byName(name: String): StickerEntity?

    @Query("SELECT sourceKey FROM stickers WHERE sourceKey != ''")
    suspend fun sourceKeys(): List<String>

    // 名字已存在时返回 -1
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(sticker: StickerEntity): Long

    // 改名撞了别的表情包的名字时什么都不改，返回 0
    @Query("UPDATE OR IGNORE stickers SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String): Int

    @Query("UPDATE stickers SET description = :text WHERE id = :id")
    suspend fun setDescription(id: Long, text: String)

    @Query("UPDATE stickers SET groupId = :groupId WHERE id IN (:ids)")
    suspend fun move(ids: List<Long>, groupId: Long)

    @Query("SELECT fileName FROM stickers WHERE id IN (:ids)")
    suspend fun fileNames(ids: List<Long>): List<String>

    // 这些表情包分别属于哪些分组（0 是未分组，不算）
    @Query("SELECT DISTINCT groupId FROM stickers WHERE id IN (:ids) AND groupId != 0")
    suspend fun groupIdsOf(ids: List<Long>): List<Long>

    @Query("SELECT COUNT(*) FROM stickers WHERE groupId = :groupId")
    suspend fun countInGroup(groupId: Long): Int

    @Query("DELETE FROM stickers WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Query("UPDATE stickers SET lastUsedAt = :time WHERE id = :id")
    suspend fun touch(id: Long, time: Long)
}

// 聊天里发出去的表情包对应库里哪一张：先按名字找；改过名的，按聊天那份文件名里的编号找（时间_s编号.后缀）
suspend fun StickerDao.findSent(filePath: String?, name: String): StickerEntity? {
    byName(name)?.let { return it }
    val fileName = filePath?.substringAfterLast('/') ?: return null
    val id = Regex("_s(\\d+)\\.").find(fileName)?.groupValues?.get(1)?.toLongOrNull() ?: return null
    return byId(id)
}
