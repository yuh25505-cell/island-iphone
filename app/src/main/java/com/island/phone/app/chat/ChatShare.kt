package com.island.phone.app.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.island.phone.IslandApplication
import com.island.phone.app.chat.conversation.MusicResolve
import com.island.phone.app.chat.conversation.looksLikeSong
import com.island.phone.data.db.MessageKind
import com.island.phone.data.db.chat.ConversationRow
import com.island.phone.data.repo.ConversationRepository
import com.island.phone.data.repo.MusicContent
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosToast
import kotlinx.coroutines.launch

// 把一首歌发给某个聊天对象：存进聊天记录、刷新会话列表、让自动回复的倒计时从头计。
// 外面音乐软件分享过来的歌、以后音乐 App 里选的歌，都走这一个入口
suspend fun sendSongToChat(app: IslandApplication, conversationId: Long, song: MusicContent): Boolean {
    app.chatMessageRepository.sendCard(conversationId, MessageKind.MUSIC, song.encode()) ?: return false
    ChatRevision.bumpConversations()
    app.autoReplyScheduler.onUserSent(conversationId)
    return true
}

// 从网易云、QQ 音乐、酷狗等软件点「分享」选岛屿机过来时，弹一个「发给谁」的选择，选完直接发出并打开那个聊天。
// text 是收到的分享文字，空字符串表示没有分享。处理完（发了、取消了、不是歌曲）调 onFinished 把它清掉
@Composable
fun ChatShareLayer(
    text: String,
    subject: String,
    onFinished: () -> Unit,
    onSent: (Long) -> Unit,
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    var song by remember { mutableStateOf<MusicContent?>(null) }
    var rows by remember { mutableStateOf<List<ConversationRow>>(emptyList()) }
    var choose by remember { mutableStateOf(false) }
    var toastText by remember { mutableStateOf("") }
    var toastOn by remember { mutableStateOf(false) }

    LaunchedEffect(text) {
        if (text.isBlank()) return@LaunchedEffect
        if (!looksLikeSong(text)) {
            toastText = "这不是歌曲分享"
            toastOn = true
            onFinished()
            return@LaunchedEffect
        }
        val list = runCatching { ConversationRepository(app.database).rows() }.getOrDefault(emptyList())
        if (list.isEmpty()) {
            toastText = "还没有聊天对象"
            toastOn = true
            onFinished()
            return@LaunchedEffect
        }
        toastText = "正在读取歌曲…"
        toastOn = true
        val read = MusicResolve.fromShare(text, subject)
        toastOn = false
        song = read
        rows = list
        choose = true
    }

    IosChoiceDialog(
        visible = choose,
        title = "发给谁",
        items = rows.map { row ->
            ChoiceItem(
                title = row.name.orEmpty().ifBlank { "未命名" },
                onClick = {
                    val picked = song
                    choose = false
                    if (picked == null) {
                        onFinished()
                    } else {
                        scope.launch {
                            val id = row.conversation.id
                            if (sendSongToChat(app, id, picked)) {
                                onSent(id)
                            } else {
                                toastText = "没发出去"
                                toastOn = true
                            }
                            onFinished()
                        }
                    }
                },
            )
        },
        cancelText = "取消",
        onDismiss = {
            choose = false
            onFinished()
        },
    )
    IosToast(visible = toastOn, text = toastText, onDismiss = { toastOn = false })
}
