package com.island.phone.data.repo

import androidx.room.withTransaction
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.MessageEntity
import com.island.phone.data.db.MessageKind
import com.island.phone.data.db.SenderType
import com.island.phone.data.db.chat.ConversationRow
import com.island.phone.data.db.chat.ConversationType
import java.io.File

// 对话页的存取（P9-1b）：读一页消息、发文字、发图片、撤回、删除、清空、清未读。只管存取，不碰界面，也不调模型
class ChatMessageRepository(private val db: IslandDatabase) {

    suspend fun header(conversationId: Long): ConversationRow? = db.conversationDao().rowById(conversationId)

    // 最新的一页，新的在前
    suspend fun latest(conversationId: Long, limit: Int): List<MessageEntity> =
        db.messageDao().latestInConversation(conversationId, limit)

    // 比 beforeSeq 更旧的一页，新的在前
    suspend fun older(conversationId: Long, beforeSeq: Long, limit: Int): List<MessageEntity> =
        db.messageDao().olderInConversation(conversationId, beforeSeq, limit)

    // 按编号取一条（引用条找原消息用），没有返回空
    suspend fun message(messageId: Long): MessageEntity? = db.messageDao().byId(messageId)

    // 我发一段文字：一个事务里写消息、改会话预览和时间。只存，不请求模型。quotedId 是引用的那条消息，0 表示没引用
    suspend fun sendText(conversationId: Long, text: String, quotedId: Long = 0L): MessageEntity? =
        insertMine(conversationId, MessageKind.TEXT, text, null, quotedId)

    // 我发一张图片：filePath 是已经存好的图片文件，content 记「宽x高」，界面按它先占好位置
    suspend fun sendImage(conversationId: Long, filePath: String, sizeText: String): MessageEntity? =
        insertMine(conversationId, MessageKind.IMAGE, sizeText, filePath, 0L)

    private suspend fun insertMine(
        conversationId: Long,
        kind: Int,
        content: String,
        filePath: String?,
        quotedId: Long,
    ): MessageEntity? = db.withTransaction {
        val row = db.conversationDao().rowById(conversationId) ?: return@withTransaction null
        val conversation = row.conversation
        val now = System.currentTimeMillis()
        val message = MessageEntity(
            charId = if (conversation.type == ConversationType.PRIVATE) conversation.targetId else 0L,
            sessionId = conversationId,
            senderType = SenderType.USER,
            kind = kind,
            content = content,
            filePath = filePath,
            createdAt = now,
            conversationId = conversationId,
            seq = db.messageDao().maxSeq(conversationId) + 1,
            quotedId = quotedId,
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

    // 只删本地这一条；图片消息连图片文件一起删
    suspend fun delete(conversationId: Long, messageId: Long) {
        val path = db.messageDao().byId(messageId)?.filePath
        db.withTransaction {
            db.messageDao().deleteById(messageId)
            refreshPreview(conversationId)
        }
        deleteFile(path)
    }

    // 清空这个会话的全部消息，会话本身和设置留着；图片文件一起删
    suspend fun clear(conversationId: Long) {
        val paths = db.messageDao().filePathsInConversation(conversationId)
        db.withTransaction {
            db.conversationDao().deleteMessages(conversationId)
            db.conversationDao().updatePreview(conversationId, 0L, "")
        }
        paths.forEach { deleteFile(it) }
    }

    // 清未读，真的清掉了返回 true
    suspend fun markRead(conversationId: Long): Boolean = db.conversationDao().clearUnread(conversationId) > 0

    private fun deleteFile(path: String?) {
        if (path.isNullOrEmpty()) return
        runCatching { File(path).delete() }
    }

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

        // 引用条和长按弹窗里显示的那一句：文字取原文一行，图片等显示方括号名字，撤回过的显示「[已撤回]」
        fun quoteLine(message: MessageEntity): String = when (message.kind) {
            MessageKind.TEXT -> message.content.replace('\n', ' ').take(60)
            MessageKind.RECALLED -> "[已撤回]"
            else -> previewOf(message, null)
        }
    }
}
