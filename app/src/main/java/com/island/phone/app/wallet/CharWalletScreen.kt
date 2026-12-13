package com.island.phone.app.wallet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.ai.wallet.WalletGeneration
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.wallet.WalletAccountEntity
import com.island.phone.data.db.wallet.WalletFlowEntity
import com.island.phone.data.db.wallet.WalletOwner
import com.island.phone.data.db.wallet.WalletSourceEntity
import com.island.phone.data.repo.WalletRevision
import com.island.phone.ui.dialog.IosActionSheet
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosToast
import com.island.phone.ui.dialog.SheetAction

private val CardColors = listOf(
    Color(0xFF2B5876) to Color(0xFF4E4376),
    Color(0xFF134E5E) to Color(0xFF3A7D5D),
    Color(0xFF8E3A59) to Color(0xFFC0653F),
    Color(0xFF232526) to Color(0xFF54585C),
    Color(0xFF1D4E9E) to Color(0xFF2F89B5),
    Color(0xFF6A3093) to Color(0xFF9A4D9E),
)

// 角色钱包（主屏幕「钱包」）：角色的卡叠在一起（照苹果钱包），点一张抽出来看；没有返回键，用系统侧滑返回
@Composable
fun CharWalletScreen(onClose: () -> Unit) {
    val colors = IslandTheme.colors
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val repo = app.walletRepository
    val revision = WalletRevision.value.intValue

    var roles by remember { mutableStateOf<List<CharacterEntity>>(emptyList()) }
    var accounts by remember { mutableStateOf<Map<Long, WalletAccountEntity>>(emptyMap()) }
    var selected by rememberSaveable { mutableLongStateOf(0L) }
    var flows by remember { mutableStateOf<List<WalletFlowEntity>>(emptyList()) }
    var sources by remember { mutableStateOf<List<WalletSourceEntity>>(emptyList()) }
    var edit by remember { mutableStateOf<WalletEdit?>(null) }
    var adding by remember { mutableStateOf(false) }
    var regenerate by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf("") }
    var toastOn by remember { mutableStateOf(false) }
    val generationMessage = WalletGeneration.message.value

    LaunchedEffect(revision, selected) {
        repo.cleanup()
        roles = repo.roles()
        accounts = roles.associate { it.id to repo.account(WalletOwner(WalletOwner.CHARACTER, it.id)) }
        val owner = WalletOwner(WalletOwner.CHARACTER, selected)
        flows = repo.flows(owner)
        sources = repo.sources(owner)
    }
    LaunchedEffect(generationMessage) {
        if (generationMessage.isNotEmpty()) {
            toast = generationMessage
            toastOn = true
            WalletGeneration.message.value = ""
        }
    }

    val role = roles.firstOrNull { it.id == selected }
    val account = accounts[selected]
    BackHandler { if (role == null) onClose() else selected = 0L }

    Box(Modifier.fillMaxSize().background(colors.background).pointerInput(Unit) { detectTapGestures { } }) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(24.dp))
            BasicText("钱包", style = TextStyle(color = colors.label, fontSize = 34.sp, fontWeight = FontWeight.Bold))
            Spacer(Modifier.height(16.dp))
            if (roles.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(top = 120.dp), contentAlignment = Alignment.Center) {
                    BasicText("还没有角色", style = TextStyle(color = colors.secondaryLabel, fontSize = 17.sp))
                }
            } else if (role == null) {
                Box(Modifier.fillMaxWidth().height((76 * (roles.size - 1) + 196).dp)) {
                    roles.forEachIndexed { index, c ->
                        RoleCard(c, accounts[c.id]?.balanceCents ?: 0L, Modifier.offset(y = (76 * index).dp)) {
                            selected = c.id
                        }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    roles.forEach { c ->
                        Box(
                            Modifier
                                .padding(end = 10.dp)
                                .border(2.dp, if (c.id == selected) colors.accent else Color.Transparent, CircleShape)
                                .tap { selected = c.id }
                                .padding(4.dp),
                        ) {
                            AvatarCircle(source = c.avatarPath.orEmpty(), name = c.name, size = 40.dp)
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                RoleCard(role, account?.balanceCents ?: 0L, Modifier) { selected = 0L }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val busy = role.id in WalletGeneration.running
                    Chip(if (busy) "生成中…" else "按人设生成", Modifier.weight(1.3f)) {
                        if (!busy) {
                            if (flows.isEmpty() && sources.isEmpty()) WalletGeneration.start(app, role) else regenerate = true
                        }
                    }
                    Chip("记一笔", Modifier.weight(1f)) { adding = true }
                    Chip("改余额", Modifier.weight(1f)) { edit = WalletEdit.BalanceForm }
                }
                val economy = account?.economy.orEmpty()
                if (economy.isNotEmpty()) {
                    Head("家庭经济")
                    BasicText(economy, style = TextStyle(color = colors.label, fontSize = 16.sp))
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Box(Modifier.weight(1f)) { Head("经济来源") }
                    BasicText(
                        "添加",
                        modifier = Modifier.tap { edit = WalletEdit.SourceForm(null) }.padding(8.dp),
                        style = TextStyle(color = colors.accent, fontSize = 15.sp),
                    )
                }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    sources.forEach { s ->
                        Column(
                            Modifier.width(150.dp).clip(RoundedCornerShape(18.dp)).background(colors.fill)
                                .tap { edit = WalletEdit.SourceMenu(s) }.padding(14.dp),
                        ) {
                            BasicText(s.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = colors.secondaryLabel, fontSize = 14.sp))
                            Spacer(Modifier.height(8.dp))
                            BasicText(money(s.amountCents), maxLines = 1, style = TextStyle(color = colors.label, fontSize = 18.sp, fontWeight = FontWeight.Bold))
                            BasicText(s.cycle, maxLines = 1, style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp))
                        }
                    }
                }
                if (flows.isNotEmpty()) Head("最近收支")
                flows.forEach { f ->
                    Row(
                        Modifier.fillMaxWidth().tap { edit = WalletEdit.FlowMenu(f) }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.width(4.dp).height(34.dp).clip(RoundedCornerShape(2.dp))
                                .background(if (f.amountCents > 0) colors.green else colors.red),
                        )
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            BasicText(f.peerName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = colors.label, fontSize = 16.sp))
                            BasicText(walletDay(f.createdAt), style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp))
                        }
                        BasicText(signedMoney(f.amountCents), style = TextStyle(color = colors.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold))
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }

        WalletEditors(
            owner = WalletOwner(WalletOwner.CHARACTER, selected),
            balance = account?.balanceCents ?: 0L,
            edit = edit,
            onEdit = { edit = it },
            gate = { it() },
            onToast = {
                toast = it
                toastOn = true
            },
        )
        IosActionSheet(
            visible = adding,
            actions = listOf(
                SheetAction(title = "收入") {
                    adding = false
                    edit = WalletEdit.FlowForm(true, null)
                },
                SheetAction(title = "支出") {
                    adding = false
                    edit = WalletEdit.FlowForm(false, null)
                },
            ),
            cancelText = "取消",
            onDismiss = { adding = false },
        )
        IosConfirmDialog(
            visible = regenerate,
            title = "重新生成会换掉现在的钱包",
            cancelText = "取消",
            confirmText = "生成",
            destructive = true,
            onConfirm = {
                regenerate = false
                if (role != null) WalletGeneration.start(app, role)
            },
            onDismiss = { regenerate = false },
        )
        IosToast(visible = toastOn, text = toast, onDismiss = { toastOn = false })
    }
}

@Composable
private fun Modifier.tap(onClick: () -> Unit): Modifier =
    this.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)

@Composable
private fun RoleCard(role: CharacterEntity, balance: Long, modifier: Modifier, onClick: () -> Unit) {
    val pair = CardColors[(role.id % CardColors.size).toInt()]
    Column(
        modifier
            .fillMaxWidth()
            .height(196.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(pair.first, pair.second)))
            .border(0.5.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
            .tap(onClick)
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AvatarCircle(source = role.avatarPath.orEmpty(), name = role.name, size = 34.dp)
            BasicText(
                role.name,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
            )
            BasicText(money(balance), maxLines = 1, style = TextStyle(color = Color.White, fontSize = 17.sp))
        }
        Spacer(Modifier.weight(1f))
        BasicText("余额", style = TextStyle(color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp))
        BasicText(money(balance), maxLines = 1, style = TextStyle(color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold))
    }
}

@Composable
private fun Chip(text: String, modifier: Modifier, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    Box(
        modifier.height(40.dp).clip(RoundedCornerShape(12.dp)).background(colors.fill).tap(onClick),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, maxLines = 1, style = TextStyle(color = colors.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
    }
}

@Composable
private fun Head(text: String) {
    BasicText(
        text,
        modifier = Modifier.padding(top = 22.dp, bottom = 8.dp),
        style = TextStyle(color = IslandTheme.colors.label, fontSize = 20.sp, fontWeight = FontWeight.Bold),
    )
}
