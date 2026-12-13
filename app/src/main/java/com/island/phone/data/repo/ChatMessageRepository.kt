package com.island.phone.data.repo

import androidx.room.withTransaction
import com.island.phone.core.text.CjkBigramTokenizer
import com.island.phone.data.db.ChatSearchEntity
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.MessageEntity
import com.island.phone.data.db.MessageKind
import com.island.phone.data.db.SenderType
import com.island.phone.data.db.chat.ConversationRow
import com.island.phone.data.db.chat.ConversationType
import java.io.File

// 对话页的存取（P9-1b）：读一页消息、发文字、发图片、发表情包、发转账、发位置、拍一拍、分享歌曲、撤回、删除、清空、清未读、搜索。只管存取，不碰界面，也不调模型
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
        insert(conversationId, SenderType.USER, MessageKind.TEXT, text, null, quotedId)

    // 我发一张图片：filePath 是已经存好的图片文件，content 记「宽x高」，界面按它先占好位置
    suspend fun sendImage(conversationId: Long, filePath: String, sizeText: String): MessageEntity? =
        insert(conversationId, SenderType.USER, MessageKind.IMAGE, sizeText, filePath, 0L)

    // 我发一个表情包（P9-1d）：filePath 是复制进聊天图片文件夹的那一份，content 记表情包名字（发给模型时用）
    suspend fun sendSticker(conversationId: Long, name: String, filePath: String): MessageEntity? =
        insert(conversationId, SenderType.USER, MessageKind.STICKER, name, filePath, 0L)

    // 我发一笔转账（P9-1e）：金额按「分」，一开始是「待收款」。钱包那边的记账由 ChatTransferRepository 管
    suspend fun sendTransfer(conversationId: Long, cents: Long, note: String): MessageEntity? =
        insert(
            conversationId,
            SenderType.USER,
            MessageKind.TRANSFER,
            TransferContent(cents, TransferStatus.PENDING, note).encode(),
            null,
            0L,
        )

    // 我发一张卡片类的消息（P9-1f）：位置、拍一拍、分享歌曲，content 已经按 ChatCardContent 里的写法编好
    suspend fun sendCard(conversationId: Long, kind: Int, content: String): MessageEntity? =
        insert(conversationId, SenderType.USER, kind, content, null, 0L)

    // 角色回复的一条（P9-1c）
    suspend fun insertReply(conversationId: Long, kind: Int, content: String, quotedId: Long = 0L): MessageEntity? =
        insert(conversationId, SenderType.CHAR, kind, content, null, quotedId)

    // 把一笔还没处理的转账改成已收款或已退回；已经处理过、不是转账的返回空（保证同一笔只处理一次）
    suspend fun settleTransfer(messageId: Long, status: Int): MessageEntity? = db.withTransaction {
        val message = db.messageDao().byId(messageId) ?: return@withTransaction null
        if (message.kind != MessageKind.TRANSFER) return@withTransaction null
        val content = TransferContent.parse(message.content) ?: return@withTransaction null
        if (content.status != TransferStatus.PENDING) return@withTransaction null
        val updated = message.copy(content = content.copy(status = status).encode())
        db.messageDao().update(updated)
        updated
    }

    // 这个会话里最近一笔还没处理的转账，senderType 是发转账的人；没有返回空
    suspend fun latestPendingTransfer(conversationId: Long, senderType: Int): MessageEntity? =
        db.messageDao().latestInConversation(conversationId, PENDING_TRANSFER_WINDOW).firstOrNull {
            it.kind == MessageKind.TRANSFER &&
                it.senderType == senderType &&
                TransferContent.parse(it.content)?.status == TransferStatus.PENDING
        }

    private suspend fun insert(
        conversationId: Long,
        senderType: Int,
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
            senderType = senderType,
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
        if (kind == MessageKind.TEXT) indexMessage(saved)
        db.conversationDao().updateLast(conversationId, id, previewOf(saved, row.name), now)
        saved
    }

    // 把一条文字消息切成「两个字一组」存进搜索索引
    private suspend fun indexMessage(message: MessageEntity) {
        val grams = CjkBigramTokenizer.tokens(message.content).distinct()
        if (grams.isEmpty()) return
        db.messageDao().insertGrams(grams.map { ChatSearchEntity(message.id, message.conversationId, it) })
    }

    // 撤回我发的、两分钟内的消息；不合条件返回空。撤回后不再能被搜到。转账涉及钱，不能撤回
    suspend fun recall(conversationId: Long, messageId: Long): MessageEntity? = db.withTransaction {
        val message = db.messageDao().byId(messageId) ?: return@withTransaction null
        val now = System.currentTimeMillis()
        val allowed = message.conversationId == conversationId &&
            message.senderType == SenderType.USER &&
            message.kind != MessageKind.RECALLED &&
            message.kind != MessageKind.TRANSFER &&
            message.kind != MessageKind.PAT &&
            now - message.createdAt <= RECALL_WINDOW_MS
        if (!allowed) return@withTransaction null
        markRecalled(message)
    }

    // 角色撤回自己最近发的那一条（P9-1c）。转账、拍一拍不撤回
    suspend fun recallLatestFromChar(conversationId: Long): MessageEntity? = db.withTransaction {
        val message = db.messageDao().latestInConversation(conversationId, 20).firstOrNull {
            it.senderType == SenderType.CHAR &&
                it.kind != MessageKind.RECALLED &&
                it.kind != MessageKind.SILENT &&
                it.kind != MessageKind.TRANSFER &&
                it.kind != MessageKind.PAT
        } ?: return@withTransaction null
        markRecalled(message)
    }

    private suspend fun markRecalled(message: MessageEntity): MessageEntity {
        val updated = message.copy(kind = MessageKind.RECALLED)
        db.messageDao().update(updated)
        db.messageDao().deleteGramsOfMessage(message.id)
        refreshPreview(message.conversationId)
        return updated
    }

    // 只删本地这一条；图片、表情包消息连复制的那份文件一起删
    suspend fun delete(conversationId: Long, messageId: Long) {
        val path = db.messageDao().byId(messageId)?.filePath
        db.withTransaction {
            db.messageDao().deleteById(messageId)
            db.messageDao().deleteGramsOfMessage(messageId)
            refreshPreview(conversationId)
        }
        deleteFile(path)
    }

    // 清空这个会话的全部消息，会话本身和设置留着；图片文件和搜索索引一起删
    suspend fun clear(conversationId: Long) {
        val paths = db.messageDao().filePathsInConversation(conversationId)
        db.withTransaction {
            db.conversationDao().deleteMessages(conversationId)
            db.messageDao().deleteGramsOfConversation(conversationId)
            db.conversationDao().updatePreview(conversationId, 0L, "")
        }
        paths.forEach { deleteFile(it) }
    }

    // 搜索这个会话里的文字消息，新的在前。搜索词切成两个字一组：两组以上要每组都命中；
    // 只有一组（一两个字、一个英文词）直接找包含它的消息
    suspend fun search(conversationId: Long, query: String, limit: Int): List<MessageEntity> {
        val text = query.trim()
        if (text.isEmpty()) return emptyList()
        val grams = CjkBigramTokenizer.tokens(text).distinct()
        if (grams.isEmpty()) return emptyList()
        val dao = db.messageDao()
        if (grams.size == 1) return dao.textContaining(conversationId, MessageKind.TEXT, text, limit)
        val ids = dao.idsMatchingAll(conversationId, grams, grams.size, limit * 3)
        if (ids.isEmpty()) return emptyList()
        val found = dao.textByIds(ids, MessageKind.TEXT)
        val exact = if (text.any { it.isWhitespace() }) found else found.filter { it.content.contains(text, ignoreCase = true) }
        return exact.take(limit)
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

        // 找「最近一笔还没处理的转账」时往回看的条数
        private const val PENDING_TRANSFER_WINDOW = 60

        // 会话列表里那一句预览，写消息时就算好存进会话行
        fun previewOf(message: MessageEntity, otherName: String?): String = when (message.kind) {
            MessageKind.TEXT -> message.content.replace('\n', ' ').take(80)
            MessageKind.IMAGE -> "[图片]"
            MessageKind.STICKER -> "[表情]"
            MessageKind.VOICE -> "[语音]"
            MessageKind.TRANSFER -> "[转账]"
            MessageKind.LOCATION -> "[位置]"
            MessageKind.MUSIC -> "[歌曲]"
            MessageKind.PAT -> PatContent.parse(message.content)?.line() ?: "拍了拍"
            MessageKind.RECALLED ->
                if (message.senderType == SenderType.USER) "你撤回了一条消息" else "${otherName.orEmpty()}撤回了一条消息"
            MessageKind.SILENT -> "已读不回"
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
