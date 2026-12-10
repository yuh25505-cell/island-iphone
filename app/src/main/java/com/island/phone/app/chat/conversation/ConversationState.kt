package com.island.phone.app.chat.conversation

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.island.phone.app.chat.ChatRevision
import com.island.phone.data.db.MessageEntity
import com.island.phone.data.db.MessageKind
import com.island.phone.data.db.SenderType
import com.island.phone.data.db.chat.ConversationRow
import com.island.phone.data.repo.ChatMessageRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// 被引用的那条消息的摘要：是不是我发的、显示的一句话、原消息还在不在
class QuoteInfo(val mine: Boolean, val text: String, val missing: Boolean)

// 对话页的状态：顶部对方信息、已经读进来的消息（新的在前，给倒着排的列表用）、输入框文字、引用、各个弹窗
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

    // 正在引用的那条消息（显示在输入栏上方），发出一条文字后清掉
    var quoting by mutableStateOf<MessageEntity?>(null)
        private set

    // 气泡上引用块要显示的内容，按被引用的消息编号缓存
    val quoteCache = mutableStateMapOf<Long, QuoteInfo>()

    // 点引用条跳过去后闪一下底色的那条消息编号，0 表示没有
    var flashId by mutableStateOf(0L)
        private set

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

    // 回复写进数据库后调用：把新的、改过的消息读进列表
    fun refresh() {
        scope.launch {
            val page = runCatching { repo.latest(conversationId, PAGE_SIZE) }.getOrNull() ?: return@launch
            page.asReversed().forEach { put(it) }
        }
    }

    // 按序号放进列表；已经有的只更新，避免同一条出现两次
    private fun put(message: MessageEntity) {
        val index = items.indexOfFirst { it.id == message.id }
        if (index >= 0) {
            if (items[index] != message) items[index] = message
            return
        }
        val position = items.indexOfFirst { it.seq < message.seq }
        if (position >= 0) items.add(position, message) else items.add(message)
    }

    // 往上翻：取比当前最旧那条更旧的一页
    fun loadMore() {
        if (!loaded || loadingMore || !hasMore) return
        scope.launch { fetchOlder() }
    }

    private suspend fun fetchOlder() {
        while (loadingMore) delay(30)
        val oldest = items.lastOrNull() ?: return
        loadingMore = true
        val page = runCatching { repo.older(conversationId, oldest.seq, PAGE_SIZE) }.getOrDefault(emptyList())
        items.addAll(page)
        hasMore = page.size >= PAGE_SIZE
        loadingMore = false
    }

    // 回车发文字：只存消息，不让对方回复；输入框为空什么都不发。有引用就带着引用一起发
    fun send(onSent: () -> Unit) {
        val text = input.trim()
        if (text.isEmpty()) return
        val quote = quoting
        input = ""
        quoting = null
        scope.launch {
            val sent = runCatching { repo.sendText(conversationId, text, quote?.id ?: 0L) }.getOrNull()
            if (sent == null) {
                if (input.isEmpty()) input = text
                if (quoting == null) quoting = quote
                return@launch
            }
            put(sent)
            ChatRevision.bumpConversations()
            onSent()
        }
    }

    // 发图片：一张一条消息，一次最多 9 张；没存成功的张直接跳过
    fun sendImages(context: Context, uris: List<Uri>, onSent: () -> Unit) {
        if (uris.isEmpty()) return
        val app = context.applicationContext
        scope.launch {
            var any = false
            uris.take(MAX_IMAGES).forEachIndexed { index, uri ->
                val imported = withContext(Dispatchers.IO) { ChatImageImporter.import(app, uri, index) }
                    ?: return@forEachIndexed
                val sent = runCatching { repo.sendImage(conversationId, imported.path, imported.sizeText) }.getOrNull()
                if (sent == null) {
                    runCatching { File(imported.path).delete() }
                    return@forEachIndexed
                }
                put(sent)
                any = true
            }
            if (any) {
                ChatRevision.bumpConversations()
                onSent()
            }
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
            if (quoteCache.containsKey(updated.id)) quoteCache[updated.id] = infoOf(updated)
            if (quoting?.id == updated.id) quoting = null
            ChatRevision.bumpConversations()
        }
    }

    fun deleteMessage(message: MessageEntity) {
        actionVisible = false
        scope.launch {
            runCatching { repo.delete(conversationId, message.id) }
            items.removeAll { it.id == message.id }
            quoteCache[message.id] = QuoteInfo(mine = false, text = "", missing = true)
            if (quoting?.id == message.id) quoting = null
            ChatRevision.bumpConversations()
        }
    }

    // 长按菜单里的「引用」：把这条放到输入栏上方
    fun startQuote(message: MessageEntity) {
        actionVisible = false
        quoting = message
    }

    fun cancelQuote() {
        quoting = null
    }

    // 气泡上要显示的引用内容：已经读进列表的直接拿，没有的去数据库查
    fun ensureQuote(id: Long) {
        if (id == 0L || quoteCache.containsKey(id)) return
        val inList = items.firstOrNull { it.id == id }
        if (inList != null) {
            quoteCache[id] = infoOf(inList)
            return
        }
        scope.launch {
            val found = runCatching { repo.message(id) }.getOrNull()
            quoteCache[id] = if (found == null || found.conversationId != conversationId) {
                QuoteInfo(mine = false, text = "", missing = true)
            } else {
                infoOf(found)
            }
        }
    }

    private fun infoOf(message: MessageEntity) = QuoteInfo(
        mine = message.senderType == SenderType.USER,
        text = ChatMessageRepository.quoteLine(message),
        missing = false,
    )

    // 点引用条找原消息在列表里的位置：没读到的就一页一页往上读，直到读到为止；原消息已经不在返回 -1
    suspend fun locate(messageId: Long): Int {
        val target = runCatching { repo.message(messageId) }.getOrNull() ?: return -1
        if (target.conversationId != conversationId) return -1
        var guard = 0
        while (guard++ < MAX_LOCATE_PAGES) {
            val index = items.indexOfFirst { it.id == messageId }
            if (index >= 0) return index
            if (!hasMore) return -1
            val oldest = items.lastOrNull() ?: return -1
            if (oldest.seq <= target.seq) return -1
            fetchOlder()
        }
        return -1
    }

    fun flash(id: Long) {
        flashId = id
        scope.launch {
            delay(1200)
            if (flashId == id) flashId = 0L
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
            quoteCache.clear()
            quoting = null
            ChatRevision.bumpConversations()
        }
    }

    companion object {
        // 每次从数据库取 40 条；离最旧的还剩 10 条时提前取下一页
        const val PAGE_SIZE = 40
        const val PREFETCH = 10

        // 相邻两条隔了五分钟以上，中间才出一行时间
        const val TIME_GAP_MS = 5 * 60 * 1000L

        // 一次最多发 9 张图
        const val MAX_IMAGES = 9

        // 找引用原消息时最多往上翻的页数
        private const val MAX_LOCATE_PAGES = 500
    }
}
