package com.island.phone.app.yunian.memory

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.app.yunian.YUNIAN_EDGE
import com.island.phone.app.yunian.YunianPage
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.settings.ApiStore
import com.island.phone.data.settings.EmbeddingPrefsStore
import com.island.phone.data.settings.YunianPrefsStore
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosFormDialog
import com.island.phone.ui.dialog.IosToast

// 屿年的向量页（P8-3）：当前接口的模型和维度、这个角色的三张统计（已生成、待生成、失败）、
// 全部重建、换模型的进度和操作、失败队列（单条重试）、失败后自动重试的三个数字。
// 只显示这个角色的数据；按角色重建不影响别的角色
@Composable
fun MemoryVectorScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = IslandTheme.colors
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember {
        MemoryVectorState(
            db = app.database,
            yunian = YunianPrefsStore(context.applicationContext),
            prefs = EmbeddingPrefsStore(context.applicationContext),
            apiStore = ApiStore(context.applicationContext),
            migrator = app.embeddingMigration,
            wake = { app.embeddingScheduler.kick() },
            scope = scope,
        )
    }
    val listState = rememberLazyListState()
    // 0 没开，1 重建范围，2 重试数字，3 选角色，4 抽样对比，5 确认开始换模型，6 确认取消重建，7 确认切换
    var dialog by remember { mutableStateOf(0) }

    LaunchedEffect(Unit) { state.start() }

    val retry = state.retry
    val progress = state.progress

    Box(Modifier.fillMaxSize()) {
        YunianPage(title = "向量", listState = listState, onBack = onBack) {
            item(key = "title") {
                BasicText(
                    text = "向量",
                    modifier = Modifier.padding(start = YUNIAN_EDGE, end = YUNIAN_EDGE, top = 2.dp, bottom = 16.dp),
                    style = TextStyle(color = colors.label, fontSize = 34.sp, fontWeight = FontWeight.Bold),
                )
            }
            if (state.loaded) {
                item(key = "api") {
                    VectorCard {
                        ValueRow("模型", state.modelName.ifBlank { "未设置" }, null)
                        RowLine()
                        ValueRow("维度", if (state.dimensions > 0) state.dimensions.toString() else "未指定", null)
                    }
                }
                if (state.roles.isNotEmpty()) {
                    item(key = "role") {
                        Column {
                            Spacer(Modifier.height(14.dp))
                            VectorCard { ValueRow("角色", state.roleName, { dialog = 3 }) }
                        }
                    }
                    item(key = "stats") {
                        Column {
                            Spacer(Modifier.height(14.dp))
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = YUNIAN_EDGE),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(Modifier.weight(1f)) { VectorStatCard(state.stats.built, "已生成", colors.label) }
                                Box(Modifier.weight(1f)) { VectorStatCard(state.stats.waiting, "待生成", colors.label) }
                                Box(Modifier.weight(1f)) {
                                    VectorStatCard(
                                        state.stats.failed,
                                        "失败",
                                        if (state.stats.failed > 0) colors.red else colors.label,
                                    )
                                }
                            }
                        }
                    }
                }
                item(key = "actions") {
                    Column {
                        Spacer(Modifier.height(24.dp))
                        VectorCard {
                            ActionRow("全部重建", colors.accent) { dialog = 1 }
                            if (progress == null) {
                                RowLine()
                                ActionRow("换成当前接口的模型", colors.accent) { dialog = 5 }
                            }
                        }
                    }
                }
                if (progress != null) {
                    item(key = "migration") {
                        Column {
                            SectionTitle("换模型")
                            VectorCard {
                                ValueRow("新模型", progress.targetModelId, null)
                                RowLine()
                                ValueRow("已建好", "${progress.built} / ${progress.total}", null)
                                RowLine()
                                ProgressBar(
                                    if (progress.total > 0) {
                                        (progress.built.toFloat() / progress.total).coerceIn(0f, 1f)
                                    } else {
                                        0f
                                    },
                                )
                                RowLine()
                                ValueRow("排队中", progress.waiting.toString(), null)
                                RowLine()
                                ValueRow("失败", progress.failed.toString(), null)
                                RowLine()
                                if (progress.paused) {
                                    ActionRow("继续", colors.accent) { state.resumeMigration() }
                                } else {
                                    ActionRow("暂停", colors.accent) { state.pauseMigration() }
                                }
                                RowLine()
                                ActionRow("抽样对比", colors.accent) { dialog = 4 }
                                if (progress.finished) {
                                    RowLine()
                                    ActionRow("确认切换", colors.accent) { dialog = 7 }
                                }
                                RowLine()
                                ActionRow("取消重建", colors.red) { dialog = 6 }
                            }
                        }
                    }
                }
                if (state.failures.isNotEmpty()) {
                    item(key = "failure_title") {
                        SectionTitle("失败队列", "全部重试") { state.retryAll() }
                    }
                    items(state.failures, key = { it.taskId }) { failure ->
                        FailureRow(failure) { state.retryOne(failure.taskId) }
                    }
                }
                item(key = "retry") {
                    Column {
                        SectionTitle("失败后自动重试")
                        VectorCard {
                            ValueRow("首次等待", minutesText(retry.baseMinutes), { dialog = 2 })
                            RowLine()
                            ValueRow("最长等待", minutesText(retry.maxMinutes), { dialog = 2 })
                            RowLine()
                            ValueRow("最多次数", retry.maxTries?.let { "$it 次" } ?: "未设置", { dialog = 2 })
                        }
                    }
                }
            }
        }

        IosChoiceDialog(
            visible = dialog == 1,
            title = "全部重建",
            items = listOf(
                ChoiceItem("这个角色", selected = true) {
                    dialog = 0
                    state.rebuild(false)
                },
                ChoiceItem("全部角色", selected = false) {
                    dialog = 0
                    state.rebuild(true)
                },
            ),
            cancelText = "取消",
            onDismiss = { dialog = 0 },
        )
        IosFormDialog(
            visible = dialog == 2,
            title = "失败后重试（分钟、次数）",
            fields = listOf(
                FormField("首次等待", maxLength = 5, number = true),
                FormField("最长等待", maxLength = 5, number = true),
                FormField("最多次数", maxLength = 3, number = true),
            ),
            values = listOf(
                retry.baseMinutes?.toString().orEmpty(),
                retry.maxMinutes?.toString().orEmpty(),
                retry.maxTries?.toString().orEmpty(),
            ),
            saveText = "保存",
            cancelText = "取消",
            onSave = { values ->
                dialog = 0
                state.saveRetry(
                    values.getOrNull(0)?.toIntOrNull(),
                    values.getOrNull(1)?.toIntOrNull(),
                    values.getOrNull(2)?.toIntOrNull(),
                )
            },
            onDismiss = { dialog = 0 },
        )
        IosChoiceDialog(
            visible = dialog == 3,
            title = "角色",
            items = state.roles.map { role ->
                ChoiceItem(role.name, selected = role.id == state.selectedId) {
                    dialog = 0
                    state.selectRole(role.id)
                }
            },
            cancelText = "取消",
            onDismiss = { dialog = 0 },
        )
        IosFormDialog(
            visible = dialog == 4,
            title = "抽样对比",
            fields = listOf(
                FormField("抽几条", maxLength = 4, number = true),
                FormField("看前几名", maxLength = 3, number = true),
            ),
            values = listOf("", ""),
            saveText = "开始",
            cancelText = "取消",
            onSave = { values ->
                dialog = 0
                val size = values.getOrNull(0)?.toIntOrNull()
                val top = values.getOrNull(1)?.toIntOrNull()
                if (size == null || size < 1 || top == null || top < 1) {
                    state.message = "两个数字都要填"
                } else {
                    state.sample(size, top)
                }
            },
            onDismiss = { dialog = 0 },
        )
        IosConfirmDialog(
            visible = dialog == 5,
            title = "换成当前接口的模型",
            message = "所有记忆用「${state.modelName.ifBlank { "未设置" }}」重新建向量，旧向量先保留",
            cancelText = "取消",
            confirmText = "开始",
            destructive = false,
            onConfirm = {
                dialog = 0
                state.startMigration()
            },
            onDismiss = { dialog = 0 },
        )
        IosConfirmDialog(
            visible = dialog == 6,
            title = "取消重建",
            message = "这次建的新向量会清掉，继续用旧模型",
            cancelText = "返回",
            confirmText = "取消重建",
            destructive = true,
            onConfirm = {
                dialog = 0
                state.cancelMigration()
            },
            onDismiss = { dialog = 0 },
        )
        IosConfirmDialog(
            visible = dialog == 7,
            title = "确认切换",
            message = "旧模型的向量会被清掉",
            cancelText = "取消",
            confirmText = "切换",
            destructive = true,
            onConfirm = {
                dialog = 0
                state.confirmSwitch()
            },
            onDismiss = { dialog = 0 },
        )
        IosToast(
            visible = state.message != null,
            text = state.message.orEmpty(),
            onDismiss = { state.message = null },
        )
    }
}

private fun minutesText(value: Int?): String = value?.let { "$it 分钟" } ?: "未设置"

@Composable
private fun SectionTitle(text: String, action: String? = null, onAction: () -> Unit = {}) {
    val colors = IslandTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = YUNIAN_EDGE + 16.dp, end = YUNIAN_EDGE + 16.dp, top = 24.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = text,
            modifier = Modifier.weight(1f),
            style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
        )
        if (action != null) {
            BasicText(
                text = action,
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onAction,
                ),
                style = TextStyle(color = colors.accent, fontSize = 15.sp),
            )
        }
    }
}

@Composable
private fun VectorCard(content: @Composable ColumnScope.() -> Unit) {
    val colors = IslandTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = YUNIAN_EDGE)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.secondaryBackground),
        content = content,
    )
}

@Composable
private fun RowLine() {
    val colors = IslandTheme.colors
    Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(colors.separator))
}

// 左边名字、右边内容；传了点击就是能点的一行，右边多一个小箭头
@Composable
private fun ValueRow(label: String, value: String, onClick: (() -> Unit)?) {
    val colors = IslandTheme.colors
    val chevron = colors.gray2
    val rowModifier = if (onClick != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
        )
    } else {
        Modifier
    }
    Row(
        Modifier.fillMaxWidth().then(rowModifier).padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(text = label, style = TextStyle(color = colors.label, fontSize = 16.sp))
        Spacer(Modifier.width(16.dp))
        BasicText(
            text = value,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
            style = TextStyle(color = colors.secondaryLabel, fontSize = 16.sp, textAlign = TextAlign.End),
        )
        if (onClick != null) {
            Spacer(Modifier.width(8.dp))
            Canvas(Modifier.size(width = 7.dp, height = 12.dp)) {
                val path = Path().apply {
                    moveTo(size.width * 0.1f, size.height * 0.05f)
                    lineTo(size.width * 0.9f, size.height * 0.5f)
                    lineTo(size.width * 0.1f, size.height * 0.95f)
                }
                drawPath(
                    path = path,
                    color = chevron,
                    style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}

@Composable
private fun ActionRow(text: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text = text, style = TextStyle(color = color, fontSize = 17.sp))
    }
}

@Composable
private fun ProgressBar(fraction: Float) {
    val colors = IslandTheme.colors
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(colors.fill)) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(colors.accent),
            )
        }
    }
}

@Composable
private fun VectorStatCard(number: Int, label: String, numberColor: Color) {
    val colors = IslandTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.secondaryBackground)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(
            text = number.toString(),
            maxLines = 1,
            style = TextStyle(color = numberColor, fontSize = 20.sp, fontWeight = FontWeight.Bold),
        )
        Spacer(Modifier.height(2.dp))
        BasicText(
            text = label,
            maxLines = 1,
            style = TextStyle(color = colors.secondaryLabel, fontSize = 11.sp),
        )
    }
}

// 失败队列里的一行：一句摘要、失败原因，右边「重试」
@Composable
private fun FailureRow(failure: VectorFailure, onRetry: () -> Unit) {
    val colors = IslandTheme.colors
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = YUNIAN_EDGE, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = failure.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.label, fontSize = 16.sp),
                )
                if (failure.reason.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        text = failure.reason,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = colors.red, fontSize = 13.sp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            BasicText(
                text = "重试",
                modifier = Modifier
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onRetry,
                    )
                    .padding(vertical = 8.dp),
                style = TextStyle(color = colors.accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
            )
        }
        Box(
            Modifier
                .padding(start = YUNIAN_EDGE)
                .fillMaxWidth()
                .height(0.5.dp)
                .background(colors.separator),
        )
    }
}
