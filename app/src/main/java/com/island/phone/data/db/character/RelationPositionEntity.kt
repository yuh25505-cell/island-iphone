package com.island.phone.data.db.character

import androidx.room.Entity

// 关系网里每个人拖到的位置。按「是哪个角色的关系网」分开存（同一个 NPC 在不同角色的网里可以摆在不同地方）。
// 位置是相对坐标（中心是 0，外圈大约是 1），跟屏幕大小、缩放无关。
// nodeKind 和关系线里一样：0 是角色或 NPC，1 是我的人设。
// 角色、人设被删除后留下的位置记录，在下次打开关系网时由 RelationDao.cleanOrphanPositions 清掉。
@Entity(
    tableName = "relation_positions",
    primaryKeys = ["rootId", "nodeKind", "nodeId"],
)
data class RelationPositionEntity(
    val rootId: Long,
    val nodeKind: Int,
    val nodeId: Long,
    val x: Float,
    val y: Float,
)
