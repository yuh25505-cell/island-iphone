package com.island.phone.data.character

import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.character.PersonaEntity
import com.island.phone.data.db.character.RelationKind
import com.island.phone.data.db.character.RelationPositionEntity
import com.island.phone.data.db.character.RelationType

// 关系网里的一个点：角色或 NPC（kind 0），或我的人设（kind 1）
data class RelationNode(val kind: Int, val id: Long) {
    companion object {
        fun character(id: Long) = RelationNode(RelationKind.CHARACTER, id)
        fun persona(id: Long) = RelationNode(RelationKind.PERSONA, id)
    }
}

// 一条有方向的关系线的内容：文字、类型、是否虚线
data class RelationEdge(val label: String, val type: Int, val dashed: Boolean)

// 一个角色的关系网：角色自己、它名下的 NPC、全部我的人设，以及它们之间已经设好的关系线（每条线有方向）。
// positions 是用户拖过的人的位置（相对坐标 x、y），没拖过的人不在里面。
class RelationTree(
    val root: CharacterEntity,
    val npcs: List<CharacterEntity>,
    val personas: List<PersonaEntity>,
    private val edges: Map<Pair<RelationNode, RelationNode>, RelationEdge>,
    val positions: Map<RelationNode, Pair<Float, Float>> = emptyMap(),
) {
    // 起点对终点的这一条线，没设过返回空
    fun edge(start: RelationNode, end: RelationNode): RelationEdge? = edges[Pair(start, end)]

    // 两个点之间的关系文字，没设过返回空字符串。先看 x 对 y，没有再看 y 对 x
    fun label(x: RelationNode, y: RelationNode): String {
        val forward = edges[Pair(x, y)]?.label.orEmpty()
        if (forward.isNotBlank()) return forward
        return edges[Pair(y, x)]?.label.orEmpty()
    }

    // 全部关系线：起点、终点、内容
    fun allEdges(): List<Triple<RelationNode, RelationNode, RelationEdge>> =
        edges.entries.map { Triple(it.key.first, it.key.second, it.value) }
}

// 关系网的读写入口。只管存取，不拼提示词。
class RelationRepository(
    private val db: IslandDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val dao get() = db.relationDao()

    // 读某个角色的关系网；这个角色不存在，或者它自己是 NPC，返回空
    suspend fun tree(rootId: Long): RelationTree? {
        val root = db.characterDao().byId(rootId) ?: return null
        if (root.isNpc) return null
        val npcs = db.characterDao().npcsOf(rootId)
        val personas = db.personaDao().all()
        val ids = listOf(rootId) + npcs.map { it.id }
        val inside = ids.toSet()
        val edges = HashMap<Pair<RelationNode, RelationNode>, RelationEdge>()
        dao.involving(ids).forEach { r ->
            val a = RelationNode(r.aKind, r.aId)
            val b = RelationNode(r.bKind, r.bId)
            val aOk = a.kind != RelationKind.CHARACTER || a.id in inside
            val bOk = b.kind != RelationKind.CHARACTER || b.id in inside
            if (aOk && bOk) edges[Pair(a, b)] = RelationEdge(r.label, r.type, r.dashed)
        }
        dao.cleanOrphanPositions()
        val positions = HashMap<RelationNode, Pair<Float, Float>>()
        dao.positions(rootId).forEach { row ->
            positions[RelationNode(row.nodeKind, row.nodeId)] = Pair(row.x, row.y)
        }
        return RelationTree(root, npcs, personas, edges, positions)
    }

    private fun valid(x: RelationNode, y: RelationNode): Boolean {
        if (x == y) return false
        if (x.kind == RelationKind.PERSONA && y.kind == RelationKind.PERSONA) return false
        return true
    }

    private fun clean(edge: RelationEdge) = RelationEdge(
        label = edge.label.take(MAX_LABEL),
        type = edge.type.coerceIn(0, RelationType.COUNT - 1),
        dashed = edge.dashed,
    )

    // 设置一条有方向的线（start 对 end）。内容全是默认就是删掉。两个点相同、或两个都是我的人设时不处理，返回 false
    suspend fun setEdge(start: RelationNode, end: RelationNode, edge: RelationEdge): Boolean {
        if (!valid(start, end)) return false
        val e = clean(edge)
        dao.setEdge(start.kind, start.id, end.kind, end.id, e.label, e.type, e.dashed, clock())
        return true
    }

    // 一对人的两条线一起设：x 对 y、y 对 x，互相态度可以不同
    suspend fun setPair(x: RelationNode, y: RelationNode, forward: RelationEdge, backward: RelationEdge): Boolean {
        if (!valid(x, y)) return false
        val f = clean(forward)
        val b = clean(backward)
        dao.setPair(
            x.kind, x.id, y.kind, y.id,
            f.label, f.type, f.dashed,
            b.label, b.type, b.dashed,
            clock(),
        )
        return true
    }

    // 老入口：两个方向设成同一句话，label 为空就是清掉。两个点相同、或两个都是我的人设时不处理，返回 false
    suspend fun setLabel(x: RelationNode, y: RelationNode, label: String): Boolean {
        if (!valid(x, y)) return false
        dao.setLabel(x.kind, x.id, y.kind, y.id, label.take(MAX_LABEL), clock())
        return true
    }

    // 关系说明（整体说明，一段话）
    suspend fun setNote(characterId: Long, text: String) {
        db.characterDao().setRelationshipNote(characterId, text, clock())
    }

    // 记住一个人在某个角色关系网里被拖到的位置
    suspend fun savePosition(rootId: Long, node: RelationNode, x: Float, y: Float) {
        dao.savePosition(RelationPositionEntity(rootId, node.kind, node.id, x, y))
    }

    // 重排：清掉某个角色关系网里记住的所有位置
    suspend fun resetPositions(rootId: Long) {
        dao.clearPositions(rootId)
    }

    companion object {
        const val MAX_LABEL = 200
    }
}
