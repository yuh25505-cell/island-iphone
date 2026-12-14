package com.island.phone.app.chat.conversation

import android.Manifest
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
import com.island.phone.data.repo.PatContent
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosFormDialog
import com.island.phone.ui.dialog.IosToast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// 卡片类消息（P9-1f）：拍一拍的提示行，以及「位置」「拍一拍」的弹窗和发送。卡片外观在 ChatCards.kt。
// 位置先选「当前位置」或「虚拟位置」：当前位置用手机定位填好地点名和地址并记下经纬度（卡片显示真实地图），虚拟位置自己随便填（卡片显示示意地图）。
// 歌曲卡片不在这里发：真实音乐软件分享进来的走 ChatShare.kt，岛屿机自己的音乐 App 做好后从那边分享

// 拍一拍那一行居中提示的文字：A 拍了拍 B；读不出来时就叫「拍了拍」
fun patText(m: MessageEntity): String = PatContent.parse(m.content)?.line() ?: "拍了拍"

// 对话页里「位置」「拍一拍」的状态和动作。onSent：我发出了一条新的
class ConversationCards(
    private val repo: ChatMessageRepository,
    private val scope: CoroutineScope,
    private val conversationId: Long,
    private val peerName: () -> String,
    private val myName: suspend () -> String,
    private val onSent: (MessageEntity) -> Unit,
) {
    var locationChoiceVisible by mutableStateOf(false)
    var locationVisible by mutableStateOf(false)
    var toastVisible by mutableStateOf(false)
    var toastText by mutableStateOf("")
    var wantLocation by mutableStateOf(false)
    var locationTitle by mutableStateOf("位置")
    var locationPrefill by mutableStateOf(listOf("", ""))
    private var spotLat: Double? = null
    private var spotLng: Double? = null
    private var locating = false

    fun openLocation() {
        locationChoiceVisible = true
    }

    // 选「发送当前位置」：先要定位权限，权限在 ConversationCardsLayer 里处理
    fun chooseReal() {
        locationChoiceVisible = false
        wantLocation = true
    }

    // 选「发送虚拟位置」：直接打开空白的填写弹窗
    fun chooseVirtual() {
        locationChoiceVisible = false
        spotLat = null
        spotLng = null
        locationTitle = "虚拟位置"
        locationPrefill = listOf("", "")
        locationVisible = true
    }

    // 定位完打开弹窗，地点名和地址已经填好；allowed 为 false 或定位不到时按虚拟位置处理，留空手动填
    fun locate(context: Context, allowed: Boolean) {
        if (locating) return
        locating = true
        scope.launch {
            if (allowed) say("正在定位…")
            val spot = if (allowed) currentSpot(context) else null
            toastVisible = false
            if (spot != null) {
                spotLat = spot.lat
                spotLng = spot.lng
                locationTitle = "当前位置"
                locationPrefill = listOf(spot.name, spot.address)
            } else {
                spotLat = null
                spotLng = null
                locationTitle = "虚拟位置"
                locationPrefill = listOf("", "")
                say("没定位到，可以手动填")
            }
            locationVisible = true
            locating = false
        }
    }

    private fun say(text: String) {
        toastText = text
        toastVisible = true
    }

    // 地点名必须填，地址可以空；当前位置会带上经纬度，虚拟位置不带
    fun submitLocation(nameText: String, addressText: String) {
        locationVisible = false
        val place = nameText.trim()
        if (place.isEmpty()) {
            say("地点名要填")
            return
        }
        val content = LocationContent(place, addressText.trim(), spotLat, spotLng)
        spotLat = null
        spotLng = null
        send(MessageKind.LOCATION, content.encode())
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

// 位置的选择、填写弹窗和提示条，盖在对话页最上面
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
    IosChoiceDialog(
        visible = c.locationChoiceVisible,
        title = "位置",
        items = listOf(
            ChoiceItem(title = "发送当前位置", onClick = { c.chooseReal() }),
            ChoiceItem(title = "发送虚拟位置", onClick = { c.chooseVirtual() }),
        ),
        cancelText = "取消",
        onDismiss = { c.locationChoiceVisible = false },
    )
    IosFormDialog(
        visible = c.locationVisible,
        title = c.locationTitle,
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
    IosToast(visible = c.toastVisible, text = c.toastText, onDismiss = { c.toastVisible = false })
}
