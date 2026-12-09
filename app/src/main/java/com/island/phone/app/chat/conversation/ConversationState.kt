package com.island.phone.app.chat.conversation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.island.phone.app.chat.ChatRevision
import com.island.phone.data.db.MessageEntity
import com.island.phone.data.db.MessageKind
import com.island.phone.data.db.SenderType
import com.island.phone.data.db.chat.ConversationRow
import com.island.phone.data.repo.ChatMessageRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// 对话页的状态：顶部对方信息、已经读进来的消息（新的在前，给倒着排的列表用）、输入框文字、各个弹窗
class ConversationState(
    private val repo: ChatMessageRepository,
    private val scope: CoroutineScope,
    val conversationId: Long,
) {
    var header by mutableStateOf<ConversationRow?>(null)
        private set
    val items = mutableStateListOf<MessageEntity>()
    var loaded by mutableStateOf(false)
        private set
    var hasMore by mutableStateOf(false)
        private set
    private var loadingMore = false

    var input by mutableStateOf("")

    // 长按一条消息出的选项弹窗；弹窗关闭动画里还要用到这条，所以消息单独留着
    var actionMessage by mutableStateOf<MessageEntity?>(null)
        private set
    var actionVisible by mutableStateOf(false)
        private set

    // 右上角「⋯」的选项弹窗，和「清空聊天」的确认弹窗
    var menuVisible by mutableStateOf(false)
        private set
    var clearVisible by mutableStateOf(false)
        private set

    fun start() {
        scope.launch {
            header = runCatching { repo.header(conversationId) }.getOrNull()
            val page = runCatching { repo.latest(conversationId, PAGE_SIZE) }.getOrDefault(emptyList())
            items.clear()
            items.addAll(page)
            hasMore = page.size >= PAGE_SIZE
            loaded = true
        }
    }

    // 往上翻：取比当前最旧那条更旧的一页
    fun loadMore() {
        if (!loaded || loadingMore || !hasMore) return
        val oldest = items.lastOrNull() ?: return
        loadingMore = true
        scope.launch {
            val page = runCatching { repo.older(conversationId, oldest.seq, PAGE_SIZE) }.getOrDefault(emptyList())
            items.addAll(page)
            hasMore = page.size >= PAGE_SIZE
            loadingMore = false
        }
    }

    // 回车发文字：只存消息，不让对方回复；输入框为空什么都不发
    fun send(onSent: () -> Unit) {
        val text = input.trim()
        if (text.isEmpty()) return
        input = ""
        scope.launch {
            val sent = runCatching { repo.sendText(conversationId, text) }.getOrNull()
            if (sent == null) {
                if (input.isEmpty()) input = text
                return@launch
            }
            items.add(0, sent)
            ChatRevision.bumpConversations()
            onSent()
        }
    }

    fun markRead() {
        scope.launch {
            val changed = runCatching { repo.markRead(conversationId) }.getOrDefault(false)
            if (changed) ChatRevision.bumpConversations()
        }
    }

    fun openAction(message: MessageEntity) {
        actionMessage = message
        actionVisible = true
    }

    fun closeAction() {
        actionVisible = false
    }

    fun canRecall(message: MessageEntity): Boolean =
        message.senderType == SenderType.USER &&
            message.kind != MessageKind.RECALLED &&
            System.currentTimeMillis() - message.createdAt <= ChatMessageRepository.RECALL_WINDOW_MS

    fun recall(message: MessageEntity) {
        actionVisible = false
        scope.launch {
            val updated = runCatching { repo.recall(conversationId, message.id) }.getOrNull() ?: return@launch
            val index = items.indexOfFirst { it.id == updated.id }
            if (index >= 0) items[index] = updated
            ChatRevision.bumpConversations()
        }
    }

    fun deleteMessage(message: MessageEntity) {
        actionVisible = false
        scope.launch {
            runCatching { repo.delete(conversationId, message.id) }
            items.removeAll { it.id == message.id }
            ChatRevision.bumpConversations()
        }
    }

    fun openMenu() {
        menuVisible = true
    }

    fun closeMenu() {
        menuVisible = false
    }

    fun askClear() {
        menuVisible = false
        clearVisible = true
    }

    fun cancelClear() {
        clearVisible = false
    }

    fun confirmClear() {
        clearVisible = false
        scope.launch {
            runCatching { repo.clear(conversationId) }
            items.clear()
            hasMore = false
            ChatRevision.bumpConversations()
        }
    }

    companion object {
        // 每次从数据库取 40 条；离最旧的还剩 10 条时提前取下一页
        const val PAGE_SIZE = 40
        const val PREFETCH = 10

        // 相邻两条隔了五分钟以上，中间才出一行时间
        const val TIME_GAP_MS = 5 * 60 * 1000L
    }
}
