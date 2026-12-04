package com.island.phone.data.db.character

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update

// 角色和 NPC 的存取。
// 名字在「角色、NPC、我的人设」里不能重名（模型输出里的人名要靠名字对应到人），检查和写入在同一个事务里做。
@Dao
abstract class CharacterDao {

    @Insert
    protected abstract suspend fun insert(character: CharacterEntity): Long

    @Update
    protected abstract suspend fun update(character: CharacterEntity)

    @Query("SELECT * FROM characters WHERE id = :id")
    abstract suspend fun byId(id: Long): CharacterEntity?

    @Query("SELECT * FROM characters ORDER BY name COLLATE NOCASE ASC, id ASC")
    abstract suspend fun all(): List<CharacterEntity>

    // 联系人列表分页：角色一段、NPC 一段
    @Query(
        "SELECT * FROM characters WHERE isNpc = :isNpc " +
            "ORDER BY name COLLATE NOCASE ASC, id ASC LIMIT :limit OFFSET :offset",
    )
    abstract suspend fun page(isNpc: Boolean, limit: Int, offset: Int): List<CharacterEntity>

    @Query(
        "SELECT * FROM characters WHERE name LIKE '%' || :keyword || '%' " +
            "ORDER BY name COLLATE NOCASE ASC, id ASC LIMIT :limit",
    )
    abstract suspend fun searchByName(keyword: String, limit: Int): List<CharacterEntity>

    @Query("SELECT COUNT(*) FROM characters WHERE isNpc = :isNpc")
    abstract suspend fun countByKind(isNpc: Boolean): Int

    @Query("SELECT COUNT(*) FROM characters WHERE name = :name COLLATE NOCASE AND id != :exceptId")
    protected abstract suspend fun charactersNamed(name: String, exceptId: Long): Int

    @Query("SELECT COUNT(*) FROM user_personas WHERE name = :name COLLATE NOCASE")
    protected abstract suspend fun personasNamed(name: String): Int

    // 这个名字有没有被别的角色、NPC 或我的人设占用。exceptId 是正在编辑的这个角色自己（新建时传 0）
    @Transaction
    open suspend fun nameTaken(name: String, exceptId: Long): Boolean =
        charactersNamed(name, exceptId) + personasNamed(name) > 0

    // 新建：名字被占用返回 NAME_TAKEN，否则返回新角色的 ID
    @Transaction
    open suspend fun createUnique(character: CharacterEntity): Long {
        if (nameTaken(character.name, 0)) return NAME_TAKEN
        return insert(character.copy(id = 0))
    }

    // 编辑角色卡：只改资料部分，人生阶段摘要和创建时间保持原样，角色卡版本号加一
    @Transaction
    open suspend fun updateCard(
        id: Long,
        name: String,
        avatarPath: String?,
        persona: String,
        tone: String,
        relationship: String,
        isNpc: Boolean,
        now: Long,
    ): Int {
        val old = byId(id) ?: return UPDATE_NOT_FOUND
        if (nameTaken(name, id)) return UPDATE_NAME_TAKEN
        update(
            old.copy(
                name = name,
                avatarPath = avatarPath,
                persona = persona,
                tone = tone,
                relationship = relationship,
                isNpc = isNpc,
                cardVersion = old.cardVersion + 1,
                updatedAt = now,
            ),
        )
        return UPDATE_OK
    }

    @Query(
        "UPDATE characters SET lifeStageSummary = :summary, lifeStageEdited = :edited, updatedAt = :now WHERE id = :id",
    )
    abstract suspend fun setLifeStage(id: Long, summary: String, edited: Boolean, now: Long)

    @Query("DELETE FROM characters WHERE id = :id")
    abstract suspend fun deleteRow(id: Long)

    companion object {
        const val NAME_TAKEN = -1L
        const val UPDATE_OK = 0
        const val UPDATE_NAME_TAKEN = 1
        const val UPDATE_NOT_FOUND = 2
    }
}
