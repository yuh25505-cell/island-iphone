package com.island.phone.data.db.character

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update

// 关系设定的存取。一对人只存一条；a 端永远是「小的点」（先比 kind，再比 id），调用方不用管先后。
@Dao
abstract class RelationDao {

    @Insert
    protected abstract suspend fun insert(relation: RelationEntity): Long

    @Update
    protected abstract suspend fun update(relation: RelationEntity)

    @Query(
        "SELECT * FROM character_relations WHERE aKind = :aKind AND aId = :aId AND bKind = :bKind AND bId = :bId LIMIT 1",
    )
    protected abstract suspend fun find(aKind: Int, aId: Long, bKind: Int, bId: Long): RelationEntity?

    @Query("DELETE FROM character_relations WHERE id = :id")
    protected abstract suspend fun deleteRow(id: Long)

    // 和这些角色、NPC 有关的全部关系（我的人设只会和角色、NPC 配对，所以这样查就够了）
    @Query(
        "SELECT * FROM character_relations WHERE (aKind = 0 AND aId IN (:ids)) OR (bKind = 0 AND bId IN (:ids))",
    )
    abstract suspend fun involving(ids: List<Long>): List<RelationEntity>

    // 设置一对人的关系；label 为空就是删掉这条关系
    @Transaction
    open suspend fun setLabel(
        kindX: Int,
        idX: Long,
        kindY: Int,
        idY: Long,
        label: String,
        now: Long,
    ) {
        val swap = kindX > kindY || (kindX == kindY && idX > idY)
        val aKind = if (swap) kindY else kindX
        val aId = if (swap) idY else idX
        val bKind = if (swap) kindX else kindY
        val bId = if (swap) idX else idY
        val old = find(aKind, aId, bKind, bId)
        val text = label.trim()
        if (text.isEmpty()) {
            if (old != null) deleteRow(old.id)
            return
        }
        if (old == null) {
            insert(
                RelationEntity(
                    aKind = aKind, aId = aId, bKind = bKind, bId = bId,
                    label = text, createdAt = now, updatedAt = now,
                ),
            )
        } else {
            update(old.copy(label = text, updatedAt = now))
        }
    }
}
