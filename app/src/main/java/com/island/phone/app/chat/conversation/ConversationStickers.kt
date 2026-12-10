package com.island.phone.app.chat.conversation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.island.phone.IslandApplication
import com.island.phone.app.chat.ChatRevision
import com.island.phone.app.chat.sticker.StickerAddDialog
import com.island.phone.app.chat.sticker.StickerAddState
import com.island.phone.app.chat.sticker.StickerItemMenu
import com.island.phone.app.chat.sticker.StickerManagerScreen
import com.island.phone.data.db.sticker.StickerEntity
import com.island.phone.data.repo.ChatMessageRepository
import com.island.phone.data.sticker.StickerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File

// 对话页里和表情包有关的东西（P9-1d）：点表情面板里的一张发出去、面板「＋」加图、长按菜单、左下角进管理页
class ConversationStickers internal constructor(
    private val library: StickerRepository,
    private val messages: ChatMessageRepository,
    private val scope: CoroutineScope,
    val addState: StickerAddState,
) {
    var managerOpen by mutableStateOf(false)
    var menuTarget by mutableStateOf<StickerEntity?>(null)
    internal var pendingGroup = 0L
    internal var launchPicker: () -> Unit = {}

    // 面板右上角「＋」：系统选图，存进当前选中的分组
    fun add(groupId: Long) {
        pendingGroup = groupId
        launchPicker()
    }

    // 发一个表情包：复制一份进聊天图片文件夹再写消息，消息里记表情包名字；发完记一下「最近用过」
    fun send(conversationId: Long, sticker: StickerEntity, onSent: () -> Unit) {
        scope.launch {
            val path = library.copyForChat(sticker) ?: return@launch
            val sent = runCatching { messages.sendSticker(conversationId, sticker.name, path) }.getOrNull()
            if (sent == null) {
                runCatching { File(path).delete() }
                return@launch
            }
            runCatching { library.markUsed(sticker.id) }
            ChatRevision.bumpConversations()
            onSent()
        }
    }
}

@Composable
fun rememberConversationStickers(): ConversationStickers {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val holder = remember {
        ConversationStickers(
            library = app.stickerRepository,
            messages = app.chatMessageRepository,
            scope = scope,
            addState = StickerAddState(context, app.stickerRepository, scope),
        )
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        holder.addState.start(uris, holder.pendingGroup)
    }
    holder.launchPicker = { picker.launch("image/*") }
    return holder
}

// 盖在对话页最上面：加图弹窗、长按菜单、管理页（从右边推进来，左右滑返回或点左上角关掉）
@Composable
fun ConversationStickerLayer(stickers: ConversationStickers) {
    StickerAddDialog(stickers.addState)
    StickerItemMenu(target = stickers.menuTarget, onClose = { stickers.menuTarget = null })
    AnimatedVisibility(
        visible = stickers.managerOpen,
        enter = slideInHorizontally(tween(300)) { it },
        exit = slideOutHorizontally(tween(250)) { it },
    ) {
        StickerManagerScreen(onClose = { stickers.managerOpen = false })
    }
}
