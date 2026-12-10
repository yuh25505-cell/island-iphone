package com.island.phone.data.repo

import androidx.room.withTransaction
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.chat.ChatSettingsEntity
import com.island.phone.data.db.chat.ConversationEntity
import com.island.phone.data.db.chat.ConversationRow
import com.island.phone.data.db.chat.ConversationType

// 会话列表的存取（P9-1a）：读列表、发起私聊、置顶、删除（可选连带删记忆）。只管存取，不碰界面
class ConversationRepository(private val db: IslandDatabase) {

    suspend fun rows(): List<ConversationRow> = db.conversationDao().rows()

    // 还没有私聊会话的角色（不含 NPC，NPC 没有私聊）
    suspend fun availableRoles(): List<CharacterEntity> {
        val have = db.conversationDao().targetIds(ConversationType.PRIVATE).toSet()
        return db.characterDao().allRoles().filter { it.id !in have }
    }

    suspend fun hasAnyRole(): Boolean = db.characterDao().countByKind(false) > 0

    // 和这个角色的私聊会话：已有就直接返回，没有就新建，同时建好这个会话的设置
    suspend fun openPrivate(charId: Long): Long = db.withTransaction {
        val dao = db.conversationDao()
        val existing = dao.idOf(ConversationType.PRIVATE, charId)
        if (existing != null) {
            existing
        } else {
            val now = System.currentTimeMillis()
            val id = dao.insert(
                ConversationEntity(
                    type = ConversationType.PRIVATE,
                    targetId = charId,
                    lastActiveAt = now,
                    createdAt = now,
                ),
            )
            dao.insertSettings(ChatSettingsEntity(conversationId = id))
            id
        }
    }

    // 置顶或取消置顶。置顶已经满了返回 false
    suspend fun setPinned(id: Long, pinned: Boolean): Boolean = db.withTransaction {
        val dao = db.conversationDao()
        if (pinned && dao.pinnedCount() >= PIN_LIMIT) {
            false
        } else {
            dao.setPinned(id, pinned, if (pinned) System.currentTimeMillis() else 0L)
            true
        }
    }

    // 删除会话：消息、搜索索引、会话设置一起删，不动钱包。alsoMemory 为真时：来源只有这个会话的记忆整条删，
    // 来源有好几个的只去掉这个会话的来源
    suspend fun delete(id: Long, alsoMemory: Boolean) {
        db.withTransaction {
            val dao = db.conversationDao()
            if (alsoMemory) {
                val memoryIds = dao.memoryIdsOf(id)
                dao.deleteMemorySourcesOf(id)
                memoryIds.forEach { memoryId ->
                    if (dao.sourceCount(memoryId) == 0) db.memoryDao().deleteMemory(memoryId)
                }
            }
            dao.deleteMessages(id)
            db.messageDao().deleteGramsOfConversation(id)
            dao.deleteSettings(id)
            dao.deleteConversation(id)
        }
    }

    companion object {
        // 置顶宫格三列三行，最多九个
        const val PIN_LIMIT = 9
    }
}
