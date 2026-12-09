package com.island.phone.data.character

import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.chat.ConversationType
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.preset.MountOwner
import com.island.phone.data.db.worldbook.WorldbookScope

// 一项「删除角色时要一起清掉的东西」。describe 是给用户看的一句话，删除确认弹窗里的清单由它拼出来
class CharacterCleanup(
    val key: String,
    val describe: String,
    val run: suspend (characterId: Long) -> Unit,
)

// 角色删除清理登记处。
// 以后每个带角色数据的模块（聊天、世界书、相册、日历……）在自己的小步里往这里登记一项清理；
// 删除角色时按登记顺序依次执行，和删除角色本身在同一个事务里，任何一项失败整体回滚。
class CharacterDeleteRegistry {
    private val items = LinkedHashMap<String, CharacterCleanup>()

    // 同一个 key 再登记会覆盖旧的
    fun register(key: String, describe: String, run: suspend (characterId: Long) -> Unit) {
        items[key] = CharacterCleanup(key, describe, run)
    }

    // 删除确认弹窗里「会一起删掉」的清单
    fun descriptions(): List<String> = items.values.map { it.describe }

    suspend fun cleanAll(characterId: Long) {
        items.values.toList().forEach { it.run(characterId) }
    }
}

// 现在已经有数据表的模块的清理。新模块做的时候在这里加一行，或者在自己的代码里调 register
object CharacterCleanups {
    // 记忆总结进度的来源键以「来源:角色ID:」开头；P6 定下新来源时往这里补
    val WATERMARK_SOURCES = listOf("chat", "meet", "dream")

    fun registerBuiltIn(registry: CharacterDeleteRegistry, db: IslandDatabase) {
        registry.register("memory", "TA 的全部记忆（含向量、来源、总结、授权）") { id ->
            WATERMARK_SOURCES.forEach { source ->
                db.memoryDao().deleteOwnerData(MemoryOwnerScope.CHARACTER, id, "$source:$id:")
            }
        }
        registry.register("relations", "TA 的关系设定和 NPC 绑定（绑 TA 的 NPC 会少一个绑定）") { id ->
            db.characterDao().cleanupRelationsOf(id)
        }
        // 挂载整条清掉；世界书里绑定了 TA 的条目，把 TA 从绑定里去掉，只剩 TA 一个的条目变成停用（不会变成所有角色都读到）
        registry.register("worldbook_mounts", "TA 在各个场景里的世界书挂载，以及世界书里只给 TA 看的条目（会变成停用）") { id ->
            db.presetDao().deleteMountsOfOwner(MountOwner.CHARACTER, id)
            db.worldbookDao().unbindOwner(WorldbookScope.CHARACTER, id, System.currentTimeMillis())
        }
        // 和 TA 的私聊会话、会话设置、全部聊天消息（P9-1a）
        registry.register("chat", "和 TA 的聊天会话和全部聊天消息") { id ->
            val dao = db.conversationDao()
            val conversationId = dao.idOf(ConversationType.PRIVATE, id)
            if (conversationId != null) {
                dao.deleteMessages(conversationId)
                dao.deleteSettings(conversationId)
                dao.deleteConversation(conversationId)
            }
            db.messageDao().deleteByChar(id)
        }
    }
}
