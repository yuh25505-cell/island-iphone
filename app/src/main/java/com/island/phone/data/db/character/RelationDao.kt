package com.island.phone.data.db.character

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update

// 关系网的存取。每条线有方向：a 是起点、b 是终点，a→b 和 b→a 是两条各自独立的线。
// 关系网里每个人拖到的位置也在这里存取。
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

    // 和这些角色、NPC 有关的全部关系线（我的人设只会和角色、NPC 连线，所以这样查就够了）
    @Query(
        "SELECT * FROM character_relations WHERE (aKind = 0 AND aId IN (:ids)) OR (bKind = 0 AND bId IN (:ids))",
    )
    abstract suspend fun involving(ids: List<Long>): List<RelationEntity>

    // 设置一条有方向的线：from → to。文字、类型、虚线都是默认（空、普通、实线）就是删掉这条线
    @Transaction
    open suspend fun setEdge(
        fromKind: Int,
        fromId: Long,
        toKind: Int,
        toId: Long,
        label: String,
        type: Int,
        dashed: Boolean,
        now: Long,
    ) {
        val old = find(fromKind, fromId, toKind, toId)
        val text = label.trim()
        if (text.isEmpty() && type == 0 && !dashed) {
            if (old != null) deleteRow(old.id)
            return
        }
        if (old == null) {
            insert(
                RelationEntity(
                    aKind = fromKind, aId = fromId, bKind = toKind, bId = toId,
                    label = text, createdAt = now, updatedAt = now,
                    type = type, dashed = dashed,
                ),
            )
        } else {
            update(old.copy(label = text, type = type, dashed = dashed, updatedAt = now))
        }
    }

    // 一对人的两条线一起设（x→y 和 y→x），放在同一个事务里
    @Transaction
    open suspend fun setPair(
        kindX: Int,
        idX: Long,
        kindY: Int,
        idY: Long,
        labelXY: String,
        typeXY: Int,
        dashedXY: Boolean,
        labelYX: String,
        typeYX: Int,
        dashedYX: Boolean,
        now: Long,
    ) {
        setEdge(kindX, idX, kindY, idY, labelXY, typeXY, dashedXY, now)
        setEdge(kindY, idY, kindX, idX, labelYX, typeYX, dashedYX, now)
    }

    // 老的「不分先后」入口：两个方向设成同一句话，各自原来的类型和虚线不动；label 为空就是删掉两条线
    @Transaction
    open suspend fun setLabel(
        kindX: Int,
        idX: Long,
        kindY: Int,
        idY: Long,
        label: String,
        now: Long,
    ) {
        val forward = find(kindX, idX, kindY, idY)
        val backward = find(kindY, idY, kindX, idX)
        setEdge(kindX, idX, kindY, idY, label, forward?.type ?: 0, forward?.dashed ?: false, now)
        setEdge(kindY, idY, kindX, idX, label, backward?.type ?: 0, backward?.dashed ?: false, now)
    }

    // 某个角色的关系网里，每个人存过的位置
    @Query("SELECT * FROM relation_positions WHERE rootId = :rootId")
    abstract suspend fun positions(rootId: Long): List<RelationPositionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun savePosition(row: RelationPositionEntity)

    // 重排：把某个角色关系网里存过的位置全部清掉，回到自动摆放
    @Query("DELETE FROM relation_positions WHERE rootId = :rootId")
    abstract suspend fun clearPositions(rootId: Long)

    // 角色或我的人设已经被删掉了，它们留下的位置记录一起清掉
    @Query(
        "DELETE FROM relation_positions WHERE rootId NOT IN (SELECT id FROM characters) " +
            "OR (nodeKind = 0 AND nodeId NOT IN (SELECT id FROM characters)) " +
            "OR (nodeKind = 1 AND nodeId NOT IN (SELECT id FROM user_personas))",
    )
    abstract suspend fun cleanOrphanPositions()
}
