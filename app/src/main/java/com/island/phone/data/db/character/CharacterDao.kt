package com.island.phone.data.db.character

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update

// 角色和 NPC 的存取。
// 名字在「角色、NPC、我的人设」里不能重名（模型输出里的人名要靠名字对应到人），检查和写入在同一个事务里做。
// NPC 绑定的角色（可多个）也在这里存取，和角色本身的增删改放在同一个事务里。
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

    // 全部角色（不含 NPC）
    @Query("SELECT * FROM characters WHERE isNpc = 0 ORDER BY name COLLATE NOCASE ASC, id ASC")
    abstract suspend fun allRoles(): List<CharacterEntity>

    // 绑定了某个角色的全部 NPC
    @Query(
        "SELECT c.* FROM characters c INNER JOIN npc_bindings b ON b.npcId = c.id " +
            "WHERE b.roleId = :roleId AND c.isNpc = 1 ORDER BY c.name COLLATE NOCASE ASC, c.id ASC",
    )
    abstract suspend fun npcsOf(roleId: Long): List<CharacterEntity>

    // 某个 NPC 绑定的全部角色编号
    @Query("SELECT roleId FROM npc_bindings WHERE npcId = :npcId ORDER BY roleId ASC")
    abstract suspend fun roleIdsOf(npcId: Long): List<Long>

    // 某个 NPC 绑定的全部角色
    @Query(
        "SELECT c.* FROM characters c INNER JOIN npc_bindings b ON b.roleId = c.id " +
            "WHERE b.npcId = :npcId ORDER BY c.name COLLATE NOCASE ASC, c.id ASC",
    )
    abstract suspend fun rolesOf(npcId: Long): List<CharacterEntity>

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

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertBindings(rows: List<NpcBindingEntity>)

    @Query("DELETE FROM npc_bindings WHERE npcId = :npcId")
    protected abstract suspend fun deleteBindingsOfNpc(npcId: Long)

    @Query("DELETE FROM npc_bindings WHERE roleId = :roleId")
    protected abstract suspend fun deleteBindingsOfRole(roleId: Long)

    @Query("DELETE FROM npc_bindings WHERE npcId = :id OR roleId = :id")
    protected abstract suspend fun deleteBindingsInvolving(id: Long)

    // 把这个 NPC 绑定的角色整体换成 roleIds。不是 NPC 时一个都不留；
    // 绑定的必须是存在的、不是 NPC 的、不是自己的角色，不符合的直接丢掉，重复的只留一条
    private suspend fun writeBindings(npcId: Long, isNpc: Boolean, roleIds: List<Long>) {
        deleteBindingsOfNpc(npcId)
        if (!isNpc) return
        val valid = roleIds.distinct().filter { roleId ->
            roleId != npcId && byId(roleId)?.isNpc == false
        }
        if (valid.isNotEmpty()) insertBindings(valid.map { NpcBindingEntity(npcId = npcId, roleId = it) })
    }

    // 新建：名字被占用返回 NAME_TAKEN，否则返回新角色的 ID
    @Transaction
    open suspend fun createUnique(character: CharacterEntity, roleIds: List<Long>): Long {
        if (nameTaken(character.name, 0)) return NAME_TAKEN
        val id = insert(character.copy(id = 0))
        writeBindings(id, character.isNpc, roleIds)
        return id
    }

    // 编辑角色卡：只改资料部分，关系整体说明、人生阶段摘要和创建时间保持原样，角色卡版本号加一
    @Transaction
    open suspend fun updateCard(
        id: Long,
        name: String,
        avatarPath: String?,
        persona: String,
        isNpc: Boolean,
        roleIds: List<Long>,
        now: Long,
    ): Int {
        val old = byId(id) ?: return UPDATE_NOT_FOUND
        if (nameTaken(name, id)) return UPDATE_NAME_TAKEN
        // 角色改成 NPC 后，原来绑定它的 NPC 不再绑它
        if (isNpc && !old.isNpc) deleteBindingsOfRole(id)
        update(
            old.copy(
                name = name,
                avatarPath = avatarPath,
                persona = persona,
                isNpc = isNpc,
                cardVersion = old.cardVersion + 1,
                updatedAt = now,
            ),
        )
        writeBindings(id, isNpc, roleIds)
        return UPDATE_OK
    }

    @Query(
        "UPDATE characters SET lifeStageSummary = :summary, lifeStageEdited = :edited, updatedAt = :now WHERE id = :id",
    )
    abstract suspend fun setLifeStage(id: Long, summary: String, edited: Boolean, now: Long)

    // 关系设定里的整体说明
    @Query(
        "UPDATE characters SET relationship = :text, cardVersion = cardVersion + 1, updatedAt = :now WHERE id = :id",
    )
    abstract suspend fun setRelationshipNote(id: Long, text: String, now: Long)

    @Query(
        "DELETE FROM character_relations WHERE (aKind = 0 AND aId = :id) OR (bKind = 0 AND bId = :id)",
    )
    protected abstract suspend fun deleteRelationsOfCharacter(id: Long)

    // 删除角色时的清理：它的全部关系设定删掉，它的绑定（它绑的角色、绑它的 NPC）一起删掉
    @Transaction
    open suspend fun cleanupRelationsOf(id: Long) {
        deleteRelationsOfCharacter(id)
        deleteBindingsInvolving(id)
    }

    @Query("DELETE FROM characters WHERE id = :id")
    abstract suspend fun deleteRow(id: Long)

    companion object {
        const val NAME_TAKEN = -1L
        const val UPDATE_OK = 0
        const val UPDATE_NAME_TAKEN = 1
        const val UPDATE_NOT_FOUND = 2
    }
}
