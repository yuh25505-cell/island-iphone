package com.island.phone.app.chat.wallet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.app.wallet.BackChevron
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.wallet.WalletOwner
import com.island.phone.ui.dialog.IosConfirmDialog
import kotlinx.coroutines.launch

enum class PayPurpose { VERIFY, SET, CHANGE, CLOSE }

private enum class PayStep { OLD, NEW, AGAIN }

// 支付密码整页：六个圆点加自带数字键盘，不弹系统键盘
@Composable
fun PayPasswordPage(owner: WalletOwner, purpose: PayPurpose, onDone: () -> Unit, onCancel: () -> Unit) {
    val colors = IslandTheme.colors
    val context = LocalContext.current
    val repo = remember { (context.applicationContext as IslandApplication).walletRepository }
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(if (purpose == PayPurpose.SET) PayStep.NEW else PayStep.OLD) }
    var input by remember { mutableStateOf("") }
    var first by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var forgot by remember { mutableStateOf(false) }

    BackHandler(onBack = onCancel)

    LaunchedEffect(input) {
        if (input.length == 6) {
            val pin = input
            when (step) {
                PayStep.OLD -> if (repo.checkPassword(owner, pin)) {
                    when (purpose) {
                        PayPurpose.CHANGE -> {
                            step = PayStep.NEW
                            error = ""
                            input = ""
                        }
                        PayPurpose.CLOSE -> {
                            repo.clearPassword(owner)
                            onDone()
                        }
                        else -> onDone()
                    }
                } else {
                    error = "密码不对"
                    input = ""
                }
                PayStep.NEW -> {
                    first = pin
                    step = PayStep.AGAIN
                    error = ""
                    input = ""
                }
                PayStep.AGAIN -> if (pin == first) {
                    repo.setPassword(owner, pin)
                    onDone()
                } else {
                    step = PayStep.NEW
                    error = "两次不一样"
                    input = ""
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(colors.background).pointerInput(Unit) { detectTapGestures { } }) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) { BackChevron(onCancel) }
            Spacer(Modifier.height(48.dp))
            BasicText(
                text = when (step) {
                    PayStep.OLD -> "输入支付密码"
                    PayStep.NEW -> "设置支付密码"
                    PayStep.AGAIN -> "再输一次"
                },
                style = TextStyle(color = colors.label, fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
            )
            Spacer(Modifier.height(32.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                repeat(6) { i ->
                    Box(
                        Modifier
                            .size(14.dp)
                            .background(if (i < input.length) colors.label else Color.Transparent, CircleShape)
                            .border(1.dp, colors.label, CircleShape),
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            BasicText(text = error, style = TextStyle(color = colors.red, fontSize = 15.sp))
            if (step == PayStep.OLD) {
                BasicText(
                    text = "忘记密码",
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { forgot = true },
                        )
                        .padding(12.dp),
                    style = TextStyle(color = colors.accent, fontSize = 15.sp),
                )
            }
            Spacer(Modifier.weight(1f))
            listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "删除"))
                .forEach { row ->
                    Row(
                        Modifier.padding(bottom = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        row.forEach { key ->
                            PayKey(key) {
                                if (key == "删除") {
                                    input = input.dropLast(1)
                                } else if (input.length < 6) {
                                    input += key
                                }
                            }
                        }
                    }
                }
            Spacer(Modifier.height(24.dp))
        }
        IosConfirmDialog(
            visible = forgot,
            title = "清除支付密码",
            cancelText = "取消",
            confirmText = "清除",
            destructive = true,
            onConfirm = {
                forgot = false
                scope.launch {
                    repo.clearPassword(owner)
                    onCancel()
                }
            },
            onDismiss = { forgot = false },
        )
    }
}

@Composable
private fun PayKey(key: String, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val digit = key.length == 1
    Box(
        Modifier
            .size(76.dp)
            .background(
                if (pressed && key.isNotEmpty()) colors.gray4 else if (digit) colors.fill else Color.Transparent,
                CircleShape,
            )
            .clickable(
                enabled = key.isNotEmpty(),
                interactionSource = source,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text = key, style = TextStyle(color = colors.label, fontSize = if (digit) 32.sp else 17.sp))
    }
}
