package com.island.phone.app.chat.wallet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.app.chat.ChatCard
import com.island.phone.app.chat.ChatPage
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.wallet.WalletFlowEntity
import com.island.phone.data.db.wallet.WalletKind
import com.island.phone.data.db.wallet.WalletStatus
import com.island.phone.data.repo.WalletRevision
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosAlertDialog
import com.island.phone.ui.dialog.IosFormDialog
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CardDay = Color(0xFF1C1C1E)
private val CardNight = Color(0xFF2C2C2E)

// 把「分」写成带两位小数和千位逗号的金额文字
fun formatCents(cents: Long): String =
    String.format(Locale.US, "%,.2f", BigDecimal.valueOf(cents).movePointLeft(2))

// 把输入的金额文字（可带正负号）转成「分」；不是数字、是零或大得离谱时返回 null
fun parseCents(text: String): Long? {
    val value = text.trim().replace(",", "").toBigDecimalOrNull() ?: return null
    val cents = value.setScale(2, RoundingMode.HALF_UP).movePointRight(2)
    if (cents.signum() == 0 || cents.abs() > BigDecimal("100000000000000")) return null
    return cents.toLong()
}

// 钱包页（P9-1e，参考苹果钱包）：聊天 → 我 → 钱包。盖在整个聊天 App 上，进出没有动画。
// 最上面一张深色圆角卡（日间也是深色，夜间略亮的深灰）放大号余额；下面并排两个药丸按钮「转账」「调整余额」；
// 再下面是流水，按日期分组，每行左边圆形头像、右边金额（收入绿色加号，支出常规色减号）；点一行弹居中详情
@Composable
fun WalletScreen(onClose: () -> Unit) {
    val colors = IslandTheme.colors
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val repo = app.walletRepository
    val scope = rememberCoroutineScope()
    val revision = WalletRevision.value.intValue

    var balance by remember { mutableStateOf(0L) }
    var flows by remember { mutableStateOf<List<WalletFlowEntity>>(emptyList()) }
    var adjustOpen by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<WalletFlowEntity?>(null) }

    LaunchedEffect(revision) {
        balance = repo.balance()
        flows = repo.flows()
    }

    BackHandler(enabled = true, onBack = onClose)

    val dayFormat = remember { SimpleDateFormat("yyyy年M月d日", Locale.CHINA) }
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.CHINA) }
    val adjustName = stringResource(R.string.wallet_adjust_name)

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.groupedBackground)
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        ChatPage(
            title = stringResource(R.string.wallet_title),
            largeTitle = false,
            backText = "",
            onBack = onClose,
        ) {
            Spacer(Modifier.height(12.dp))
            Column(
                Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (colors.isDark) CardNight else CardDay)
                    .padding(horizontal = 24.dp, vertical = 28.dp),
            ) {
                BasicText(
                    text = stringResource(R.string.wallet_balance),
                    style = TextStyle(color = Color.White.copy(alpha = 0.6f), fontSize = 15.sp),
                )
                Spacer(Modifier.height(8.dp))
                BasicText(
                    text = formatCents(balance),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold),
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 转账的流程跟着「消息类型」那一步（P9-1f）做，这里先把按钮放好
                Pill(stringResource(R.string.wallet_transfer), Modifier.weight(1f)) { }
                Pill(stringResource(R.string.wallet_adjust), Modifier.weight(1f)) { adjustOpen = true }
            }
            Spacer(Modifier.height(20.dp))

            val groups = flows.groupBy { dayFormat.format(Date(it.createdAt)) }
            groups.forEach { (day, rows) ->
                BasicText(
                    text = day,
                    modifier = Modifier.padding(start = 32.dp, bottom = 6.dp, top = 8.dp),
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
                )
                ChatCard {
                    rows.forEachIndexed { index, flow ->
                        FlowRow(
                            flow = flow,
                            time = timeFormat.format(Date(flow.createdAt)),
                            divider = index < rows.lastIndex,
                            onClick = { detail = flow },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        IosFormDialog(
            visible = adjustOpen,
            title = stringResource(R.string.wallet_adjust),
            fields = listOf(FormField(label = stringResource(R.string.wallet_amount_label), maxLength = 14)),
            values = listOf(""),
            saveText = stringResource(R.string.wallet_ok),
            cancelText = stringResource(R.string.wallet_cancel),
            onSave = { values ->
                adjustOpen = false
                val cents = parseCents(values.firstOrNull().orEmpty())
                if (cents != null) scope.launch { repo.adjust(cents, adjustName) }
            },
            onDismiss = { adjustOpen = false },
        )

        val shown = detail
        IosAlertDialog(
            visible = shown != null,
            title = shown?.let { kindText(it.kind) }.orEmpty(),
            message = shown?.let { detailText(it, dayFormat, timeFormat) }.orEmpty(),
            okText = stringResource(R.string.wallet_close),
            onDismiss = { detail = null },
            align = TextAlign.Start,
        )
    }
}

@Composable
private fun Pill(text: String, modifier: Modifier, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    Box(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(50))
            .background(colors.groupedCard)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            style = TextStyle(color = colors.accent, fontSize = 16.sp, fontWeight = FontWeight.Medium),
        )
    }
}

@Composable
private fun FlowRow(flow: WalletFlowEntity, time: String, divider: Boolean, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val income = flow.amountCents > 0
    Box(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AvatarCircle(source = flow.peerAvatar, name = flow.peerName, size = 40.dp)
            Spacer(Modifier.padding(start = 12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = flow.peerName,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.label, fontSize = 16.sp),
                )
                BasicText(
                    text = time + "  " + statusText(flow.status),
                    maxLines = 1,
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
                )
            }
            Spacer(Modifier.padding(start = 12.dp))
            BasicText(
                text = (if (income) "+" else "-") + formatCents(kotlin.math.abs(flow.amountCents)),
                maxLines = 1,
                style = TextStyle(
                    color = if (income) colors.green else colors.label,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        }
        if (divider) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 68.dp)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(colors.separator),
            )
        }
    }
}

@Composable
private fun statusText(status: Int): String = stringResource(
    when (status) {
        WalletStatus.PENDING -> R.string.wallet_status_pending
        WalletStatus.RECEIVED -> R.string.wallet_status_received
        WalletStatus.RETURNED -> R.string.wallet_status_returned
        else -> R.string.wallet_status_done
    },
)

@Composable
private fun kindText(kind: Int): String = stringResource(
    when (kind) {
        WalletKind.TRANSFER -> R.string.wallet_kind_transfer
        WalletKind.ORDER -> R.string.wallet_kind_order
        else -> R.string.wallet_kind_adjust
    },
)

@Composable
private fun detailText(flow: WalletFlowEntity, day: SimpleDateFormat, time: SimpleDateFormat): String {
    val income = flow.amountCents > 0
    val lines = mutableListOf(
        stringResource(R.string.wallet_detail_peer) + "：" + flow.peerName,
        stringResource(R.string.wallet_detail_amount) + "：" + (if (income) "+" else "-") + formatCents(kotlin.math.abs(flow.amountCents)),
        stringResource(R.string.wallet_detail_time) + "：" + day.format(Date(flow.createdAt)) + " " + time.format(Date(flow.createdAt)),
        stringResource(R.string.wallet_detail_status) + "：" + statusText(flow.status),
    )
    if (flow.note.isNotBlank()) lines += stringResource(R.string.wallet_detail_note) + "：" + flow.note
    return lines.joinToString("\n")
}
