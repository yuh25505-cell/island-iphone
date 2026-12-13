package com.island.phone.app.chat.conversation

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.app.chat.wallet.PayPasswordPage
import com.island.phone.app.chat.wallet.PayPurpose
import com.island.phone.app.wallet.money
import com.island.phone.app.wallet.parseCents
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.MessageEntity
import com.island.phone.data.db.SenderType
import com.island.phone.data.db.wallet.WalletOwner
import com.island.phone.data.repo.ChatTransferRepository
import com.island.phone.data.repo.TransferContent
import com.island.phone.data.repo.TransferFail
import com.island.phone.data.repo.TransferStatus
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosFormDialog
import com.island.phone.ui.dialog.IosToast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// 转账（P9-1e、P9-1f）：橙色转账卡片、「＋」面板里的「转账」填写弹窗、点对方发来的转账选收款或退回、开了支付密码时先输密码。
// 卡片颜色按状态变：还没处理是橙色，已收款、已退回变灰色。两边的卡片长得一样，只在状态文字上有区别

private val TRANSFER_CARD_WIDTH = 224.dp

@Composable
fun ChatTransferBubble(
    content: TransferContent?,
    fromMe: Boolean,
    flash: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    val colors = IslandTheme.colors
    val click by rememberUpdatedState(onClick)
    val longPress by rememberUpdatedState(onLongPress)
    val flashAlpha by animateFloatAsState(if (flash) 0.3f else 0f, tween(300), label = "transferFlash")
    val settled = content != null && content.status != TransferStatus.PENDING
    val base = if (settled) colors.gray else colors.orange
    val status = when {
        content == null -> ""
        content.status == TransferStatus.RECEIVED -> "已收款"
        content.status == TransferStatus.RETURNED -> "已退回"
        fromMe -> "待对方收款"
        else -> "待收款"
    }
    Column(
        Modifier
            .width(TRANSFER_CARD_WIDTH)
            .clip(RoundedCornerShape(14.dp))
            .background(base)
            .background(Color.White.copy(alpha = flashAlpha))
            .pointerInput(Unit) {
                detectTapGestures(onTap = { click() }, onLongPress = { longPress() })
            },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(38.dp).background(Color.White.copy(alpha = 0.25f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = "¥",
                    style = TextStyle(color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = money(content?.cents ?: 0L),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.SemiBold),
                )
                if (content != null && content.note.isNotBlank()) {
                    BasicText(
                        text = content.note,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp),
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.35f)))
        BasicText(
            text = status,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            style = TextStyle(color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp),
        )
    }
}

// 对话页里转账的状态和动作。onSent：我发出了一条新的；onChanged：某一条的处理状态变了
class ConversationTransfers(
    private val repo: ChatTransferRepository,
    private val scope: CoroutineScope,
    private val conversationId: Long,
    private val peerName: () -> String,
    private val onSent: (MessageEntity) -> Unit,
    private val onChanged: (MessageEntity) -> Unit,
) {
    var formVisible by mutableStateOf(false)
    var receiveVisible by mutableStateOf(false)
    var toastVisible by mutableStateOf(false)
    var toastText by mutableStateOf("")

    // 正在要输支付密码的那个钱包；空表示没在输
    var gateOwner by mutableStateOf<WalletOwner?>(null)
        private set
    private var gateAction: (() -> Unit)? = null
    private var receiveTarget: MessageEntity? = null

    fun openForm() {
        formVisible = true
    }

    private fun say(text: String) {
        toastText = text
        toastVisible = true
    }

    // 填完金额和备注点「转账」：先检查金额和余额，开了支付密码就先输密码，再真的发出去
    fun submit(amountText: String, noteText: String) {
        formVisible = false
        val cents = parseCents(amountText)
        if (cents == null || cents <= 0L) {
            say("金额要填对")
            return
        }
        val note = noteText.trim()
        scope.launch {
            val owner = repo.myOwner()
            if (owner == null) {
                say("还没有设置我的人设")
                return@launch
            }
            if (repo.balance(owner) < cents) {
                say("余额不足")
                return@launch
            }
            val go: () -> Unit = {
                scope.launch {
                    val result = repo.send(conversationId, cents, note, peerName())
                    val sent = result.message
                    if (sent != null) {
                        onSent(sent)
                    } else {
                        say(if (result.fail == TransferFail.NOT_ENOUGH) "余额不足" else "没发出去")
                    }
                }
            }
            if (repo.hasPassword(owner)) {
                gateAction = go
                gateOwner = owner
            } else {
                go()
            }
        }
    }

    fun passGate() {
        val action = gateAction
        gateAction = null
        gateOwner = null
        action?.invoke()
    }

    fun cancelGate() {
        gateAction = null
        gateOwner = null
    }

    // 点一笔转账：只有对方发来、还没处理的才弹「收款 / 退回」，其他的只是看
    fun tap(message: MessageEntity) {
        val content = TransferContent.parse(message.content) ?: return
        if (message.senderType == SenderType.CHAR && content.status == TransferStatus.PENDING) {
            receiveTarget = message
            receiveVisible = true
        }
    }

    fun receive(accept: Boolean) {
        val target = receiveTarget ?: return
        receiveVisible = false
        receiveTarget = null
        scope.launch {
            val updated = if (accept) repo.accept(target, peerName()) else repo.giveBack(target)
            if (updated != null) onChanged(updated)
        }
    }

    fun title(): String {
        val content = receiveTarget?.let { TransferContent.parse(it.content) }
        return if (content == null) "" else money(content.cents)
    }
}

// 转账的弹窗和支付密码页，盖在对话页最上面
@Composable
fun ConversationTransferLayer(t: ConversationTransfers) {
    IosFormDialog(
        visible = t.formVisible,
        title = "转账",
        fields = listOf(
            FormField(label = "金额", maxLength = 12),
            FormField(label = "备注", maxLength = 40),
        ),
        values = listOf("", ""),
        saveText = "转账",
        cancelText = "取消",
        onSave = { values -> t.submit(values.getOrElse(0) { "" }, values.getOrElse(1) { "" }) },
        onDismiss = { t.formVisible = false },
    )
    IosChoiceDialog(
        visible = t.receiveVisible,
        title = t.title(),
        items = listOf(
            ChoiceItem(title = "收款", onClick = { t.receive(true) }),
            ChoiceItem(title = "退回", onClick = { t.receive(false) }),
        ),
        cancelText = "取消",
        onDismiss = { t.receiveVisible = false },
    )
    IosToast(visible = t.toastVisible, text = t.toastText, onDismiss = { t.toastVisible = false })
    val gate = t.gateOwner
    if (gate != null) {
        PayPasswordPage(
            owner = gate,
            purpose = PayPurpose.VERIFY,
            onDone = { t.passGate() },
            onCancel = { t.cancelGate() },
        )
    }
}
