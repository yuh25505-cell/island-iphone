package com.island.phone.app.chat.conversation

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.island.phone.data.db.MessageEntity
import com.island.phone.data.db.MessageKind
import com.island.phone.data.repo.ChatMessageRepository
import com.island.phone.data.repo.LocationContent
import com.island.phone.data.repo.MusicContent
import com.island.phone.data.repo.PatContent
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosFormDialog
import com.island.phone.ui.dialog.IosToast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// 卡片类消息（P9-1f）：拍一拍的提示行，以及「位置」「分享歌曲」「拍一拍」的弹窗和发送。卡片外观在 ChatCards.kt。
// 位置先用手机定位填好地址；歌曲会读剪贴板里音乐软件复制的链接自动填好

// 拍一拍那一行居中提示的文字：A 拍了拍 B；读不出来时就叫「拍了拍」
fun patText(m: MessageEntity): String = PatContent.parse(m.content)?.line() ?: "拍了拍"

// 对话页里「位置」「分享歌曲」「拍一拍」的状态和动作。onSent：我发出了一条新的
class ConversationCards(
    private val repo: ChatMessageRepository,
    private val scope: CoroutineScope,
    private val conversationId: Long,
    private val peerName: () -> String,
    private val myName: suspend () -> String,
    private val onSent: (MessageEntity) -> Unit,
) {
    var locationVisible by mutableStateOf(false)
    var musicVisible by mutableStateOf(false)
    var toastVisible by mutableStateOf(false)
    var toastText by mutableStateOf("")
    var wantLocation by mutableStateOf(false)
    var wantMusic by mutableStateOf(false)
    var locationPrefill by mutableStateOf(listOf("", ""))
    var musicPrefill by mutableStateOf(listOf("", "", "", ""))
    private var locating = false

    fun openLocation() {
        wantLocation = true
    }

    // 定位完打开弹窗，地址已经填好；allowed 为 false 或定位不到时留空手动填
    fun locate(context: Context, allowed: Boolean) {
        if (locating) return
        locating = true
        scope.launch {
            if (allowed) say("正在定位…")
            val place = if (allowed) currentPlace(context) else null
            toastVisible = false
            locationPrefill = if (place != null) listOf("我的位置", place) else listOf("", "")
            if (place == null) say("没定位到，可以手动填")
            locationVisible = true
            locating = false
        }
    }

    fun openMusic() {
        wantMusic = true
    }

    // 剪贴板里是音乐链接就先填好
    fun showMusic(clip: String) {
        val song = parseSong(clip)
        musicPrefill = if (musicSource(song.url) != "音乐") {
            listOf(song.url, song.title, song.artist, "")
        } else {
            listOf("", "", "", "")
        }
        musicVisible = true
    }

    private fun say(text: String) {
        toastText = text
        toastVisible = true
    }

    // 地点名必须填，地址可以空
    fun submitLocation(nameText: String, addressText: String) {
        locationVisible = false
        val place = nameText.trim()
        if (place.isEmpty()) {
            say("地点名要填")
            return
        }
        send(MessageKind.LOCATION, LocationContent(place, addressText.trim()).encode())
    }

    // 链接栏可以直接粘整段分享文字；链接跟在附言后面存，卡片上不显示
    fun submitMusic(linkText: String, titleText: String, artistText: String, noteText: String) {
        musicVisible = false
        val song = parseSong(linkText)
        val title = titleText.trim().ifEmpty { song.title }
        if (title.isEmpty()) {
            say("歌名要填")
            return
        }
        val artist = artistText.trim().ifEmpty { song.artist }
        val note = "${noteText.trim()} ${song.url}".trim()
        send(MessageKind.MUSIC, MusicContent(title, artist, note).encode())
    }

    // 拍一拍对方：一行「我的名字 拍了拍 对方名字」，不让对方自动回复
    fun pat() {
        val peer = peerName()
        if (peer.isBlank()) return
        scope.launch {
            val me = myName().ifBlank { "我" }
            send(MessageKind.PAT, PatContent(me, peer).encode())
        }
    }

    private fun send(kind: Int, content: String) {
        scope.launch {
            val sent = repo.sendCard(conversationId, kind, content)
            if (sent != null) onSent(sent) else say("没发出去")
        }
    }
}

// 位置、分享歌曲的填写弹窗和提示条，盖在对话页最上面
@Composable
fun ConversationCardsLayer(c: ConversationCards) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        c.locate(context, result.values.any { it })
    }
    LaunchedEffect(c.wantLocation) {
        if (!c.wantLocation) return@LaunchedEffect
        c.wantLocation = false
        val names = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (names.any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) {
            c.locate(context, true)
        } else {
            permission.launch(names)
        }
    }
    LaunchedEffect(c.wantMusic) {
        if (!c.wantMusic) return@LaunchedEffect
        c.wantMusic = false
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        c.showMusic(clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty())
    }
    IosFormDialog(
        visible = c.locationVisible,
        title = "位置",
        fields = listOf(
            FormField(label = "地点名", maxLength = 30),
            FormField(label = "地址", maxLength = 60),
        ),
        values = c.locationPrefill,
        saveText = "发送",
        cancelText = "取消",
        onSave = { values -> c.submitLocation(values.getOrElse(0) { "" }, values.getOrElse(1) { "" }) },
        onDismiss = { c.locationVisible = false },
    )
    IosFormDialog(
        visible = c.musicVisible,
        title = "分享歌曲",
        fields = listOf(
            FormField(label = "链接", maxLength = 300),
            FormField(label = "歌名", maxLength = 40),
            FormField(label = "歌手", maxLength = 40),
            FormField(label = "附言", maxLength = 60),
        ),
        values = c.musicPrefill,
        saveText = "发送",
        cancelText = "取消",
        onSave = { v ->
            c.submitMusic(v.getOrElse(0) { "" }, v.getOrElse(1) { "" }, v.getOrElse(2) { "" }, v.getOrElse(3) { "" })
        },
        onDismiss = { c.musicVisible = false },
    )
    IosToast(visible = c.toastVisible, text = c.toastText, onDismiss = { c.toastVisible = false })
}
