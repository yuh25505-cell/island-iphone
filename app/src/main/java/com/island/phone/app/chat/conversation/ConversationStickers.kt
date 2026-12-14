package com.island.phone.app.chat.conversation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.island.phone.IslandApplication
import com.island.phone.app.chat.ChatRevision
import com.island.phone.app.chat.sticker.StickerGroupMenu
import com.island.phone.app.chat.sticker.StickerImportHost
import com.island.phone.app.chat.sticker.StickerItemMenu
import com.island.phone.app.chat.sticker.StickerPasteDialog
import com.island.phone.data.db.MessageEntity
import com.island.phone.data.db.sticker.StickerEntity
import com.island.phone.data.db.sticker.StickerGroupEntity
import com.island.phone.data.repo.ChatMessageRepository
import com.island.phone.data.sticker.StickerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// 对话页里和表情包有关的东西（P9-1d）：点表情面板里的一张发出去、面板「＋」的导入文件和粘贴导入、长按菜单、分组改名和删除、
// 把聊天里角色发的表情包加回我的库（P9-1f）
class ConversationStickers internal constructor(
    private val library: StickerRepository,
    private val messages: ChatMessageRepository,
    private val scope: CoroutineScope,
) {
    var menuTarget by mutableStateOf<StickerEntity?>(null)
    var groupTarget by mutableStateOf<StickerGroupEntity?>(null)
    var pasteGroup by mutableStateOf<Long?>(null)
    internal var launchFilePicker: () -> Unit = {}

    // 面板「＋」→ 导入文件：系统选文件，后台导入
    fun importFile() {
        launchFilePicker()
    }

    // 面板「＋」→ 粘贴导入：打开粘贴弹窗，存进当前选中的分组
    fun openPaste(groupId: Long) {
        pasteGroup = groupId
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

    // 我的库里有没有叫这个名字的
    suspend fun inLibrary(name: String): Boolean = library.all().any { it.name == name }

    // 把聊天里的一张表情包存进我的库（放在未分组）
    fun keep(message: MessageEntity) {
        val path = message.filePath ?: return
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { runCatching { File(path).readBytes() }.getOrNull() } ?: return@launch
            runCatching {
                library.addImage(
                    bytes = bytes,
                    wantedName = message.content,
                    description = "",
                    groupId = 0L,
                    sourceKey = "chat:${message.id}:${System.currentTimeMillis()}",
                )
            }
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
        )
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) app.stickerRepository.startImport(uri)
    }
    holder.launchFilePicker = { picker.launch(arrayOf("*/*")) }
    return holder
}

// 盖在对话页最上面：长按菜单、分组改名和删除、粘贴导入弹窗、导入进度和结果
@Composable
fun ConversationStickerLayer(stickers: ConversationStickers) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    StickerItemMenu(target = stickers.menuTarget, onClose = { stickers.menuTarget = null })
    StickerGroupMenu(target = stickers.groupTarget, onClose = { stickers.groupTarget = null })
    StickerPasteDialog(groupId = stickers.pasteGroup, onClose = { stickers.pasteGroup = null })
    StickerImportHost(app.stickerRepository)
}
