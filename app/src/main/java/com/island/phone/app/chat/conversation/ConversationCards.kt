package com.island.phone.app.chat.conversation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.core.theme.IslandTheme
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

// 卡片类消息（P9-1f）：位置卡片、分享歌曲卡片、拍一拍的居中提示行，以及「＋」面板里「位置」「分享歌曲」「拍一拍」的填写弹窗和发送。
// 位置先用手机定位填好地址，再确认发送（定位不到也能手动填）；歌曲等 P9-7 做好后再改成从音乐里选

private val CARD_WIDTH = 224.dp
private val CARD_SHAPE = RoundedCornerShape(14.dp)

// 位置卡片：上面一块画着街道和大头针的小地图，下面是地点名和地址
@Composable
fun ChatLocationBubble(
    content: LocationContent?,
    flash: Boolean,
    onLongPress: () -> Unit,
) {
    val colors = IslandTheme.colors
    val longPress by rememberUpdatedState(onLongPress)
    val flashAlpha by animateFloatAsState(if (flash) 0.35f else 0f, tween(300), label = "locationFlash")
    val accent = colors.accent
    val road = colors.background
    Column(
        Modifier
            .width(CARD_WIDTH)
            .clip(CARD_SHAPE)
            .background(colors.gray5)
            .background(accent.copy(alpha = flashAlpha))
            .pointerInput(Unit) { detectTapGestures(onLongPress = { longPress() }) },
    ) {
        Canvas(Modifier.fillMaxWidth().height(84.dp)) {
            val w = size.width
            val h = size.height
            val thick = 6.dp.toPx()
            drawRect(accent.copy(alpha = 0.12f))
            drawLine(road, Offset(0f, h * 0.35f), Offset(w, h * 0.5f), thick, StrokeCap.Round)
            drawLine(road, Offset(w * 0.3f, 0f), Offset(w * 0.4f, h), thick, StrokeCap.Round)
            drawLine(road, Offset(w * 0.72f, 0f), Offset(w * 0.62f, h), thick * 0.7f, StrokeCap.Round)
            val cx = w * 0.5f
            val cy = h * 0.4f
            val head = 10.dp.toPx()
            val tip = Path().apply {
                moveTo(cx - head * 0.75f, cy + head * 0.6f)
                lineTo(cx, cy + head * 2.1f)
                lineTo(cx + head * 0.75f, cy + head * 0.6f)
                close()
            }
            drawPath(tip, accent)
            drawCircle(accent, radius = head, center = Offset(cx, cy))
            drawCircle(Color.White, radius = head * 0.4f, center = Offset(cx, cy))
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            BasicText(
                text = content?.name.orEmpty(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
            )
            if (content != null && content.address.isNotBlank()) {
                BasicText(
                    text = content.address,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
                )
            }
        }
    }
}

// 分享歌曲卡片：左边一块带音符的封面，右边歌名和歌手，有附言时下面再列一行
@Composable
fun ChatMusicBubble(
    content: MusicContent?,
    flash: Boolean,
    onLongPress: () -> Unit,
) {
    val colors = IslandTheme.colors
    val longPress by rememberUpdatedState(onLongPress)
    val flashAlpha by animateFloatAsState(if (flash) 0.35f else 0f, tween(300), label = "musicFlash")
    Column(
        Modifier
            .width(CARD_WIDTH)
            .clip(CARD_SHAPE)
            .background(colors.gray5)
            .background(colors.accent.copy(alpha = flashAlpha))
            .pointerInput(Unit) { detectTapGestures(onLongPress = { longPress() }) },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).background(colors.accent),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(22.dp)) {
                    val w = size.width
                    val h = size.height
                    val line = 2.dp.toPx()
                    drawCircle(Color.White, radius = w * 0.17f, center = Offset(w * 0.34f, h * 0.76f))
                    drawLine(Color.White, Offset(w * 0.5f, h * 0.76f), Offset(w * 0.5f, h * 0.18f), line, StrokeCap.Round)
                    drawLine(Color.White, Offset(w * 0.5f, h * 0.18f), Offset(w * 0.84f, h * 0.34f), line, StrokeCap.Round)
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = content?.title.orEmpty(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                )
                if (content != null && content.artist.isNotBlank()) {
                    BasicText(
                        text = content.artist,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
                    )
                }
            }
        }
        if (content != null && content.note.isNotBlank()) {
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.label.copy(alpha = 0.12f)))
            BasicText(
                text = content.note,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
            )
        }
    }
}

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
    var locationPrefill by mutableStateOf(listOf("", ""))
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

    // 歌名必须填，歌手和附言可以空
    fun submitMusic(titleText: String, artistText: String, noteText: String) {
        musicVisible = false
        val title = titleText.trim()
        if (title.isEmpty()) {
            say("歌名要填")
            return
        }
        send(MessageKind.MUSIC, MusicContent(title, artistText.trim(), noteText.trim()).encode())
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
            FormField(label = "歌名", maxLength = 40),
            FormField(label = "歌手", maxLength = 40),
            FormField(label = "附言", maxLength = 60),
        ),
        values = listOf("", "", ""),
        saveText = "发送",
        cancelText = "取消",
        onSave = { values ->
            c.submitMusic(values.getOrElse(0) { "" }, values.getOrElse(1) { "" }, values.getOrElse(2) { "" })
        },
        onDismiss = { c.musicVisible = false },
    )
    IosToast(visible = c.toastVisible, text = c.toastText, onDismiss = { c.toastVisible = false })
}
