package com.island.phone.data.db.character

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update

// 我的人设的存取。名字和角色、NPC 一起不能重名。至少保留一个人设，同一时间只有一个正在使用。
@Dao
abstract class PersonaDao {

    @Insert
    protected abstract suspend fun insert(persona: PersonaEntity): Long

    @Update
    protected abstract suspend fun update(persona: PersonaEntity)

    @Query("SELECT * FROM user_personas WHERE id = :id")
    abstract suspend fun byId(id: Long): PersonaEntity?

    @Query("SELECT * FROM user_personas ORDER BY isCurrent DESC, updatedAt DESC, id DESC")
    abstract suspend fun all(): List<PersonaEntity>

    @Query("SELECT * FROM user_personas WHERE isCurrent = 1 LIMIT 1")
    abstract suspend fun current(): PersonaEntity?

    @Query("SELECT COUNT(*) FROM user_personas")
    abstract suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM user_personas WHERE name = :name COLLATE NOCASE AND id != :exceptId")
    protected abstract suspend fun personasNamed(name: String, exceptId: Long): Int

    @Query("SELECT COUNT(*) FROM characters WHERE name = :name COLLATE NOCASE")
    protected abstract suspend fun charactersNamed(name: String): Int

    @Query("UPDATE user_personas SET isCurrent = 0")
    protected abstract suspend fun clearCurrent()

    @Query("UPDATE user_personas SET isCurrent = 1 WHERE id = :id")
    protected abstract suspend fun markCurrent(id: Long)

    @Query("SELECT * FROM user_personas ORDER BY updatedAt DESC, id DESC LIMIT 1")
    protected abstract suspend fun latest(): PersonaEntity?

    @Query("DELETE FROM user_personas WHERE id = :id")
    protected abstract suspend fun deleteRow(id: Long)

    // 这个人设和各角色、NPC 之间的关系设定
    @Query(
        "DELETE FROM character_relations WHERE (aKind = 1 AND aId = :id) OR (bKind = 1 AND bId = :id)",
    )
    protected abstract suspend fun deleteRelationsOf(id: Long)

    // 这个名字有没有被别的人设、角色或 NPC 占用。exceptId 是正在编辑的这个人设自己（新建时传 0）
    @Transaction
    open suspend fun nameTaken(name: String, exceptId: Long): Boolean =
        personasNamed(name, exceptId) + charactersNamed(name) > 0

    // 新建：名字被占用返回 NAME_TAKEN，否则返回新人设的 ID。第一个人设自动成为正在使用的
    @Transaction
    open suspend fun createUnique(persona: PersonaEntity): Long {
        if (nameTaken(persona.name, 0)) return NAME_TAKEN
        val makeCurrent = persona.isCurrent || count() == 0
        if (makeCurrent) clearCurrent()
        return insert(persona.copy(id = 0, isCurrent = makeCurrent))
    }

    @Transaction
    open suspend fun updateCard(id: Long, name: String, avatarPath: String?, body: String, now: Long): Int {
        val old = byId(id) ?: return UPDATE_NOT_FOUND
        if (nameTaken(name, id)) return UPDATE_NAME_TAKEN
        update(old.copy(name = name, avatarPath = avatarPath, body = body, updatedAt = now))
        return UPDATE_OK
    }

    // 切换正在使用的人设。找不到这个人设返回 false
    @Transaction
    open suspend fun setCurrent(id: Long): Boolean {
        if (byId(id) == null) return false
        clearCurrent()
        markCurrent(id)
        return true
    }

    // 删除一个人设：只剩一个时不删；删掉的是正在使用的，就改用最近修改的另一个；它的关系设定一起删掉
    @Transaction
    open suspend fun deleteSafely(id: Long): Int {
        val target = byId(id) ?: return DELETE_NOT_FOUND
        if (count() <= 1) return DELETE_LAST_ONE
        deleteRelationsOf(id)
        deleteRow(id)
        if (target.isCurrent) {
            latest()?.let { markCurrent(it.id) }
        }
        return DELETE_OK
    }

    companion object {
        const val NAME_TAKEN = -1L
        const val UPDATE_OK = 0
        const val UPDATE_NAME_TAKEN = 1
        const val UPDATE_NOT_FOUND = 2
        const val DELETE_OK = 0
        const val DELETE_LAST_ONE = 1
        const val DELETE_NOT_FOUND = 2
    }
}
