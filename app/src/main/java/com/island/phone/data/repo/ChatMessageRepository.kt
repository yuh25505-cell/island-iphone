package com.island.phone.data.repo

import androidx.room.withTransaction
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.MessageEntity
import com.island.phone.data.db.MessageKind
import com.island.phone.data.db.SenderType
import com.island.phone.data.db.chat.ConversationRow
import com.island.phone.data.db.chat.ConversationType

// 对话页的存取（P9-1b）：读一页消息、发文字、撤回、删除、清空、清未读。只管存取，不碰界面，也不调模型
class ChatMessageRepository(private val db: IslandDatabase) {

    suspend fun header(conversationId: Long): ConversationRow? = db.conversationDao().rowById(conversationId)

    // 最新的一页，新的在前
    suspend fun latest(conversationId: Long, limit: Int): List<MessageEntity> =
        db.messageDao().latestInConversation(conversationId, limit)

    // 比 beforeSeq 更旧的一页，新的在前
    suspend fun older(conversationId: Long, beforeSeq: Long, limit: Int): List<MessageEntity> =
        db.messageDao().olderInConversation(conversationId, beforeSeq, limit)

    // 我发一段文字：一个事务里写消息、改会话预览和时间。只存，不请求模型
    suspend fun sendText(conversationId: Long, text: String): MessageEntity? = db.withTransaction {
        val row = db.conversationDao().rowById(conversationId) ?: return@withTransaction null
        val conversation = row.conversation
        val now = System.currentTimeMillis()
        val message = MessageEntity(
            charId = if (conversation.type == ConversationType.PRIVATE) conversation.targetId else 0L,
            sessionId = conversationId,
            senderType = SenderType.USER,
            kind = MessageKind.TEXT,
            content = text,
            createdAt = now,
            conversationId = conversationId,
            seq = db.messageDao().maxSeq(conversationId) + 1,
        )
        val id = db.messageDao().insert(message)
        val saved = message.copy(id = id)
        db.conversationDao().updateLast(conversationId, id, previewOf(saved, row.name), now)
        saved
    }

    // 撤回我发的、两分钟内的消息；不合条件返回空
    suspend fun recall(conversationId: Long, messageId: Long): MessageEntity? = db.withTransaction {
        val message = db.messageDao().byId(messageId) ?: return@withTransaction null
        val now = System.currentTimeMillis()
        val allowed = message.conversationId == conversationId &&
            message.senderType == SenderType.USER &&
            message.kind != MessageKind.RECALLED &&
            now - message.createdAt <= RECALL_WINDOW_MS
        if (!allowed) return@withTransaction null
        val updated = message.copy(kind = MessageKind.RECALLED)
        db.messageDao().update(updated)
        refreshPreview(conversationId)
        updated
    }

    // 只删本地这一条
    suspend fun delete(conversationId: Long, messageId: Long) {
        db.withTransaction {
            db.messageDao().deleteById(messageId)
            refreshPreview(conversationId)
        }
    }

    // 清空这个会话的全部消息，会话本身和设置留着
    suspend fun clear(conversationId: Long) {
        db.withTransaction {
            db.conversationDao().deleteMessages(conversationId)
            db.conversationDao().updatePreview(conversationId, 0L, "")
        }
    }

    // 清未读，真的清掉了返回 true
    suspend fun markRead(conversationId: Long): Boolean = db.conversationDao().clearUnread(conversationId) > 0

    private suspend fun refreshPreview(conversationId: Long) {
        val last = db.messageDao().lastInConversation(conversationId)
        val name = db.conversationDao().rowById(conversationId)?.name
        db.conversationDao().updatePreview(
            conversationId,
            last?.id ?: 0L,
            if (last == null) "" else previewOf(last, name),
        )
    }

    companion object {
        const val RECALL_WINDOW_MS = 2 * 60 * 1000L

        // 会话列表里那一句预览，写消息时就算好存进会话行
        fun previewOf(message: MessageEntity, otherName: String?): String = when (message.kind) {
            MessageKind.TEXT -> message.content.replace('\n', ' ').take(80)
            MessageKind.IMAGE -> "[图片]"
            MessageKind.STICKER -> "[表情]"
            MessageKind.VOICE -> "[语音]"
            MessageKind.TRANSFER -> "[转账]"
            MessageKind.RECALLED ->
                if (message.senderType == SenderType.USER) "你撤回了一条消息" else "${otherName.orEmpty()}撤回了一条消息"
            else -> message.content.replace('\n', ' ').take(80)
        }
    }
}
