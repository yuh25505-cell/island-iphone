package com.island.phone.app.chat.wallet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.app.wallet.BackChevron
import com.island.phone.app.wallet.WalletEdit
import com.island.phone.app.wallet.WalletEditors
import com.island.phone.app.wallet.money
import com.island.phone.app.wallet.signedMoney
import com.island.phone.app.wallet.walletDay
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.character.PersonaEntity
import com.island.phone.data.db.wallet.WalletAccountEntity
import com.island.phone.data.db.wallet.WalletFlowEntity
import com.island.phone.data.db.wallet.WalletKind
import com.island.phone.data.db.wallet.WalletOwner
import com.island.phone.data.db.wallet.WalletSourceEntity
import com.island.phone.data.repo.WalletRevision
import com.island.phone.ui.dialog.IosActionSheet
import com.island.phone.ui.dialog.IosToast
import com.island.phone.ui.dialog.SheetAction
import java.util.Calendar

private const val HOME = 0
private const val SOURCES = 1
private const val BILLS = 2

// 我的钱包（聊天 → 我 → 钱包）：每个人设一份。大号居中余额、三个圆按钮、本月收支条、三行入口
@Composable
fun WalletScreen(onClose: () -> Unit) {
    val colors = IslandTheme.colors
    val context = LocalContext.current
    val repo = remember { (context.applicationContext as IslandApplication).walletRepository }
    val revision = WalletRevision.value.intValue

    var personas by remember { mutableStateOf<List<PersonaEntity>>(emptyList()) }
    var personaId by rememberSaveable { mutableLongStateOf(0L) }
    var account by remember { mutableStateOf<WalletAccountEntity?>(null) }
    var flows by remember { mutableStateOf<List<WalletFlowEntity>>(emptyList()) }
    var sources by remember { mutableStateOf<List<WalletSourceEntity>>(emptyList()) }
    var page by rememberSaveable { mutableStateOf(HOME) }
    var filter by rememberSaveable { mutableStateOf(0) }
    var edit by remember { mutableStateOf<WalletEdit?>(null) }
    var switching by remember { mutableStateOf(false) }
    var payMenu by remember { mutableStateOf(false) }
    var payPurpose by remember { mutableStateOf<PayPurpose?>(null) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    var toast by remember { mutableStateOf("") }
    var toastOn by remember { mutableStateOf(false) }

    LaunchedEffect(revision, personaId) {
        repo.cleanup()
        personas = repo.personas()
        if (personas.none { it.id == personaId }) personaId = personas.firstOrNull()?.id ?: 0L
        if (personaId != 0L) {
            val owner = WalletOwner(WalletOwner.PERSONA, personaId)
            account = repo.account(owner)
            flows = repo.flows(owner)
            sources = repo.sources(owner)
        }
    }

    BackHandler { if (page == HOME) onClose() else page = HOME }

    val owner = WalletOwner(WalletOwner.PERSONA, personaId)
    val current = account?.takeIf { it.ownerId == personaId }
    val balance = current?.balanceCents ?: 0L
    val hasPassword = current?.payHash?.isNotEmpty() == true
    val persona = personas.firstOrNull { it.id == personaId }

    Box(Modifier.fillMaxSize().background(colors.groupedBackground).pointerInput(Unit) { detectTapGestures { } }) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp)) {
                Box(Modifier.align(Alignment.CenterStart)) {
                    BackChevron { if (page == HOME) onClose() else page = HOME }
                }
                if (page == HOME && persona != null) {
                    Row(
                        Modifier
                            .align(Alignment.Center)
                            .clip(RoundedCornerShape(50))
                            .background(colors.groupedCard)
                            .tap { switching = true }
                            .padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AvatarCircle(source = persona.avatarPath.orEmpty(), name = persona.name, size = 26.dp)
                        Spacer(Modifier.width(8.dp))
                        BasicText(persona.name + "  ⌄", maxLines = 1, style = TextStyle(color = colors.label, fontSize = 15.sp))
                    }
                } else if (page != HOME) {
                    BasicText(
                        text = if (page == SOURCES) "经济来源" else "账单",
                        modifier = Modifier.align(Alignment.Center),
                        style = TextStyle(color = colors.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
                    )
                }
                if (page == SOURCES) {
                    BasicText(
                        text = "添加",
                        modifier = Modifier.align(Alignment.CenterEnd).tap { edit = WalletEdit.SourceForm(null) }.padding(10.dp),
                        style = TextStyle(color = colors.accent, fontSize = 17.sp),
                    )
                }
            }
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                if (persona != null) {
                    when (page) {
                        SOURCES -> if (sources.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            Group {
                                sources.forEach { s ->
                                    Line(s.name, money(s.amountCents) + "  " + s.cycle) { edit = WalletEdit.SourceMenu(s) }
                                }
                            }
                        } else {
                            Empty("暂无经济来源")
                        }
                        BILLS -> {
                            Row(
                                Modifier.padding(top = 8.dp, bottom = 16.dp).fillMaxWidth()
                                    .clip(RoundedCornerShape(9.dp)).background(colors.fill).padding(2.dp),
                            ) {
                                listOf("全部", "收入", "支出").forEachIndexed { i, name ->
                                    Box(
                                        Modifier.weight(1f).height(30.dp).clip(RoundedCornerShape(7.dp))
                                            .background(if (filter == i) colors.groupedCard else Color.Transparent)
                                            .tap { filter = i },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        BasicText(name, style = TextStyle(color = colors.label, fontSize = 14.sp))
                                    }
                                }
                            }
                            val shown = flows.filter {
                                filter == 0 || (filter == 1 && it.amountCents > 0) || (filter == 2 && it.amountCents < 0)
                            }
                            if (shown.isEmpty()) {
                                Empty("暂无账单")
                            } else {
                                Group {
                                    shown.forEach { f ->
                                        Line(
                                            title = f.peerName,
                                            value = signedMoney(f.amountCents),
                                            sub = walletDay(f.createdAt) + if (f.note.isEmpty()) "" else "  " + f.note,
                                            valueColor = if (f.amountCents > 0) colors.green else colors.label,
                                        ) { edit = WalletEdit.FlowMenu(f) }
                                    }
                                }
                            }
                        }
                        else -> {
                            Column(
                                Modifier.fillMaxWidth().padding(top = 36.dp, bottom = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                BasicText("余额", style = TextStyle(color = colors.secondaryLabel, fontSize = 15.sp))
                                Spacer(Modifier.height(6.dp))
                                BasicText(
                                    money(balance),
                                    maxLines = 1,
                                    style = TextStyle(color = colors.label, fontSize = 46.sp, fontWeight = FontWeight.Light),
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                Round("＋", "收入") { edit = WalletEdit.FlowForm(true, null) }
                                Round("－", "支出") { edit = WalletEdit.FlowForm(false, null) }
                                Round("＝", "改余额") { edit = WalletEdit.BalanceForm }
                            }
                            Spacer(Modifier.height(24.dp))
                            val start = Calendar.getInstance().apply {
                                set(Calendar.DAY_OF_MONTH, 1)
                                set(Calendar.HOUR_OF_DAY, 0)
                                set(Calendar.MINUTE, 0)
                                set(Calendar.SECOND, 0)
                            }.timeInMillis
                            val month = flows.filter { it.createdAt >= start && it.kind != WalletKind.ADJUST }
                            val income = month.filter { it.amountCents > 0 }.sumOf { it.amountCents }
                            val expense = -month.filter { it.amountCents < 0 }.sumOf { it.amountCents }
                            val top = maxOf(income, expense, 1L)
                            Group {
                                Column(Modifier.padding(16.dp)) {
                                    BasicText(
                                        "本月",
                                        style = TextStyle(color = colors.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
                                    )
                                    Bar("收入", income, income.toFloat() / top, colors.green)
                                    Bar("支出", expense, expense.toFloat() / top, colors.red)
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            Group {
                                Line("账单", "${flows.size} 笔  ›") { page = BILLS }
                                Line("经济来源", "${sources.size} 项  ›") { page = SOURCES }
                                Line("支付密码", if (hasPassword) "已开启  ›" else "未开启  ›") {
                                    if (hasPassword) payMenu = true else payPurpose = PayPurpose.SET
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }

        WalletEditors(
            owner = owner,
            balance = balance,
            edit = edit,
            onEdit = { edit = it },
            gate = { action -> if (hasPassword) pending = action else action() },
            onToast = {
                toast = it
                toastOn = true
            },
        )
        IosActionSheet(
            visible = switching,
            actions = personas.map { p ->
                SheetAction(title = p.name, selected = p.id == personaId) {
                    personaId = p.id
                    switching = false
                }
            },
            cancelText = "取消",
            onDismiss = { switching = false },
        )
        IosActionSheet(
            visible = payMenu,
            actions = listOf(
                SheetAction(title = "修改支付密码") {
                    payMenu = false
                    payPurpose = PayPurpose.CHANGE
                },
                SheetAction(title = "关闭支付密码", destructive = true) {
                    payMenu = false
                    payPurpose = PayPurpose.CLOSE
                },
            ),
            cancelText = "取消",
            onDismiss = { payMenu = false },
        )
        IosToast(visible = toastOn, text = toast, onDismiss = { toastOn = false })

        val purpose = payPurpose
        if (purpose != null) {
            PayPasswordPage(owner, purpose, onDone = { payPurpose = null }, onCancel = { payPurpose = null })
        }
        if (pending != null) {
            PayPasswordPage(
                owner = owner,
                purpose = PayPurpose.VERIFY,
                onDone = {
                    val action = pending
                    pending = null
                    action?.invoke()
                },
                onCancel = { pending = null },
            )
        }
    }
}

@Composable
private fun Modifier.tap(onClick: () -> Unit): Modifier =
    this.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)

@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(IslandTheme.colors.groupedCard),
        content = content,
    )
}

@Composable
private fun Line(
    title: String,
    value: String,
    sub: String = "",
    valueColor: Color = IslandTheme.colors.secondaryLabel,
    onClick: () -> Unit,
) {
    val colors = IslandTheme.colors
    Row(
        Modifier.fillMaxWidth().tap(onClick).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = colors.label, fontSize = 17.sp))
            if (sub.isNotEmpty()) {
                BasicText(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp))
            }
        }
        Spacer(Modifier.width(12.dp))
        BasicText(value, maxLines = 1, style = TextStyle(color = valueColor, fontSize = 16.sp))
    }
}

@Composable
private fun Round(glyph: String, name: String, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.tap(onClick)) {
        Box(Modifier.size(56.dp).background(colors.groupedCard, CircleShape), contentAlignment = Alignment.Center) {
            BasicText(glyph, style = TextStyle(color = colors.accent, fontSize = 24.sp))
        }
        Spacer(Modifier.height(6.dp))
        BasicText(name, style = TextStyle(color = colors.label, fontSize = 13.sp))
    }
}

@Composable
private fun Bar(name: String, cents: Long, fraction: Float, color: Color) {
    val colors = IslandTheme.colors
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth()) {
        BasicText(name, modifier = Modifier.weight(1f), style = TextStyle(color = colors.secondaryLabel, fontSize = 15.sp))
        BasicText(money(cents), style = TextStyle(color = colors.label, fontSize = 15.sp))
    }
    Spacer(Modifier.height(6.dp))
    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(colors.fill)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(8.dp).background(color))
    }
}

@Composable
private fun Empty(text: String) {
    Box(Modifier.fillMaxWidth().padding(top = 80.dp), contentAlignment = Alignment.Center) {
        BasicText(text, style = TextStyle(color = IslandTheme.colors.secondaryLabel, fontSize = 17.sp))
    }
}
