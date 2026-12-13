package com.island.phone.app.wallet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.island.phone.IslandApplication
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.wallet.WalletFlowEntity
import com.island.phone.data.db.wallet.WalletKind
import com.island.phone.data.db.wallet.WalletOwner
import com.island.phone.data.db.wallet.WalletSourceEntity
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosActionSheet
import com.island.phone.ui.dialog.IosFormDialog
import com.island.phone.ui.dialog.SheetAction
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatCents(cents: Long): String =
    String.format(Locale.US, "%,.2f", BigDecimal.valueOf(cents).movePointLeft(2))

fun money(cents: Long): String = (if (cents < 0) "-¥" else "¥") + formatCents(kotlin.math.abs(cents))

fun signedMoney(cents: Long): String = (if (cents > 0) "+" else "") + money(cents)

fun walletDay(time: Long): String = SimpleDateFormat("M月d日", Locale.CHINA).format(Date(time))

// 金额文字转成「分」；不是数字或大得离谱返回 null
fun parseCents(text: String): Long? {
    val value = text.trim().replace(",", "").toBigDecimalOrNull() ?: return null
    val cents = value.setScale(2, RoundingMode.HALF_UP).movePointRight(2)
    if (cents.abs() > BigDecimal("100000000000000")) return null
    return cents.toLong()
}

// 钱包里所有正在开着的编辑弹窗
sealed interface WalletEdit {
    class FlowForm(val income: Boolean, val old: WalletFlowEntity?) : WalletEdit
    class SourceForm(val old: WalletSourceEntity?) : WalletEdit
    object BalanceForm : WalletEdit
    class FlowMenu(val flow: WalletFlowEntity) : WalletEdit
    class SourceMenu(val source: WalletSourceEntity) : WalletEdit
}

@Composable
fun BackChevron(onClick: () -> Unit) {
    val color = IslandTheme.colors.accent
    Box(
        Modifier
            .size(44.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(11.dp, 20.dp)) {
            val w = 2.5.dp.toPx()
            drawLine(color, Offset(size.width, 0f), Offset(0f, size.height / 2), w, StrokeCap.Round)
            drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height), w, StrokeCap.Round)
        }
    }
}

// gate：动钱之前先过一道（我的钱包开了支付密码时要先输密码）
@Composable
fun WalletEditors(
    owner: WalletOwner,
    balance: Long,
    edit: WalletEdit?,
    onEdit: (WalletEdit?) -> Unit,
    gate: (() -> Unit) -> Unit,
    onToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val repo = app.walletRepository
    val scope = rememberCoroutineScope()

    val flowForm = edit as? WalletEdit.FlowForm
    val lastIncome = remember { booleanArrayOf(true) }
    if (flowForm != null) lastIncome[0] = flowForm.income
    IosFormDialog(
        visible = flowForm != null,
        title = if (lastIncome[0]) "收入" else "支出",
        fields = listOf(
            FormField(label = "名目", maxLength = 20),
            FormField(label = "金额", maxLength = 14),
            FormField(label = "备注", maxLength = 40),
        ),
        values = flowForm?.old?.let {
            listOf(it.peerName, BigDecimal.valueOf(kotlin.math.abs(it.amountCents)).movePointLeft(2).toPlainString(), it.note)
        } ?: listOf("", "", ""),
        saveText = "保存",
        cancelText = "取消",
        onSave = { v ->
            val form = flowForm
            val cents = parseCents(v[1])
            val title = v[0].trim()
            onEdit(null)
            if (form != null) {
                if (title.isEmpty() || cents == null || cents <= 0) {
                    onToast("名目和金额要填对")
                } else {
                    val signed = if (form.income) cents else -cents
                    val after = balance - (form.old?.amountCents ?: 0L) + signed
                    if (!form.income && after < 0) {
                        onToast("余额不足")
                    } else {
                        val save: () -> Unit = {
                            scope.launch {
                                val old = form.old
                                if (old == null) {
                                    val kind = if (form.income) WalletKind.INCOME else WalletKind.EXPENSE
                                    repo.addFlow(owner, signed, kind, title, v[2].trim())
                                } else {
                                    repo.updateFlow(old, signed, title, v[2].trim())
                                }
                            }
                        }
                        if (form.income && form.old == null) save() else gate(save)
                    }
                }
            }
        },
        onDismiss = { onEdit(null) },
    )

    val sourceForm = edit as? WalletEdit.SourceForm
    IosFormDialog(
        visible = sourceForm != null,
        title = "经济来源",
        fields = listOf(
            FormField(label = "名称", maxLength = 20),
            FormField(label = "金额", maxLength = 14),
            FormField(label = "周期", maxLength = 10),
        ),
        values = sourceForm?.old?.let {
            listOf(it.name, BigDecimal.valueOf(it.amountCents).movePointLeft(2).toPlainString(), it.cycle)
        } ?: listOf("", "", ""),
        saveText = "保存",
        cancelText = "取消",
        onSave = { v ->
            val old = sourceForm?.old
            val cents = parseCents(v[1])
            val name = v[0].trim()
            onEdit(null)
            if (name.isEmpty() || cents == null || cents <= 0) {
                onToast("名称和金额要填对")
            } else {
                scope.launch { repo.saveSource(owner, old, name, cents, v[2].trim()) }
            }
        },
        onDismiss = { onEdit(null) },
    )

    IosFormDialog(
        visible = edit == WalletEdit.BalanceForm,
        title = "修改余额",
        fields = listOf(FormField(label = "余额", maxLength = 14)),
        values = listOf(""),
        saveText = "保存",
        cancelText = "取消",
        onSave = { v ->
            val cents = parseCents(v[0])
            onEdit(null)
            if (cents == null) {
                onToast("金额要填数字")
            } else if (cents != balance) {
                gate { scope.launch { repo.addFlow(owner, cents - balance, WalletKind.ADJUST, "修改余额") } }
            }
        },
        onDismiss = { onEdit(null) },
    )

    val flowMenu = edit as? WalletEdit.FlowMenu
    IosActionSheet(
        visible = flowMenu != null,
        actions = if (flowMenu == null) {
            emptyList()
        } else {
            buildList {
                val flow = flowMenu.flow
                if (flow.kind == WalletKind.INCOME || flow.kind == WalletKind.EXPENSE) {
                    add(SheetAction(title = "修改") { onEdit(WalletEdit.FlowForm(flow.amountCents > 0, flow)) })
                }
                add(
                    SheetAction(title = "删除", destructive = true) {
                        onEdit(null)
                        gate { scope.launch { repo.deleteFlow(flow) } }
                    },
                )
            }
        },
        cancelText = "取消",
        onDismiss = { onEdit(null) },
    )

    val sourceMenu = edit as? WalletEdit.SourceMenu
    IosActionSheet(
        visible = sourceMenu != null,
        actions = if (sourceMenu == null) {
            emptyList()
        } else {
            listOf(
                SheetAction(title = "修改") { onEdit(WalletEdit.SourceForm(sourceMenu.source)) },
                SheetAction(title = "删除", destructive = true) {
                    onEdit(null)
                    scope.launch { repo.deleteSource(sourceMenu.source) }
                },
            )
        },
        cancelText = "取消",
        onDismiss = { onEdit(null) },
    )
}
