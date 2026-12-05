package com.island.phone.data.character

import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.character.PersonaEntity
import com.island.phone.data.db.character.RelationKind

// 关系树里的一个点：角色或 NPC（kind 0），或我的人设（kind 1）
data class RelationNode(val kind: Int, val id: Long) {
    companion object {
        fun character(id: Long) = RelationNode(RelationKind.CHARACTER, id)
        fun persona(id: Long) = RelationNode(RelationKind.PERSONA, id)
    }
}

// 一个角色的关系树：角色自己、它名下的 NPC、全部我的人设，以及它们两两之间已经设好的关系
class RelationTree(
    val root: CharacterEntity,
    val npcs: List<CharacterEntity>,
    val personas: List<PersonaEntity>,
    private val labels: Map<Pair<RelationNode, RelationNode>, String>,
) {
    // 两个点之间的关系，没设过返回空字符串。不分先后
    fun label(x: RelationNode, y: RelationNode): String =
        labels[x to y] ?: labels[y to x] ?: ""
}

// 关系设定的读写入口。只管存取，不拼提示词。
class RelationRepository(
    private val db: IslandDatabase,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val dao get() = db.relationDao()

    // 读某个角色的关系树；这个角色不存在，或者它自己是 NPC，返回空
    suspend fun tree(rootId: Long): RelationTree? {
        val root = db.characterDao().byId(rootId) ?: return null
        if (root.isNpc) return null
        val npcs = db.characterDao().npcsOf(rootId)
        val personas = db.personaDao().all()
        val ids = listOf(rootId) + npcs.map { it.id }
        val inside = ids.toSet()
        val labels = HashMap<Pair<RelationNode, RelationNode>, String>()
        dao.involving(ids).forEach { r ->
            val a = RelationNode(r.aKind, r.aId)
            val b = RelationNode(r.bKind, r.bId)
            val aOk = a.kind != RelationKind.CHARACTER || a.id in inside
            val bOk = b.kind != RelationKind.CHARACTER || b.id in inside
            if (aOk && bOk) labels[a to b] = r.label
        }
        return RelationTree(root, npcs, personas, labels)
    }

    // 设置两个点之间的关系，label 为空就是清掉。两个点相同、或两个都是我的人设时不处理，返回 false
    suspend fun setLabel(x: RelationNode, y: RelationNode, label: String): Boolean {
        if (x == y) return false
        if (x.kind == RelationKind.PERSONA && y.kind == RelationKind.PERSONA) return false
        dao.setLabel(x.kind, x.id, y.kind, y.id, label.take(MAX_LABEL), clock())
        return true
    }

    // 关系说明（整体说明，一段话）
    suspend fun setNote(characterId: Long, text: String) {
        db.characterDao().setRelationshipNote(characterId, text, clock())
    }

    companion object {
        const val MAX_LABEL = 200
    }
}
