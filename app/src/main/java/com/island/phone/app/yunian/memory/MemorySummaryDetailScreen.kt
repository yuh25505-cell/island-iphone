package com.island.phone.app.yunian.memory

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.app.yunian.YUNIAN_EDGE
import com.island.phone.app.yunian.YunianPage
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosLongTextDialog
import com.island.phone.ui.dialog.IosToast

// 一条阶段总结的详情页（P8-4）：时间段、来源、版本（人工确认或模型整理）、正文、引用的记忆（点一条跳到那条记忆）；
// 底下「编辑」「恢复到模型建议版本」（只有改过才出现）「删除」。
// 编辑后标成人工确认；模型整理的版本一直留着，随时能恢复
@Composable
fun MemorySummaryDetailScreen(
    id: Long,
    onBack: () -> Unit,
    onOpenMemory: (Long) -> Unit,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val colors = IslandTheme.colors
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember(id) { MemorySummaryDetailState(app.database, id, scope) }
    val listState = rememberLazyListState()
    // 0 没开，1 编辑正文，2 确认恢复，3 确认删除
    var dialog by remember { mutableStateOf(0) }

    LaunchedEffect(id) { state.start() }
    LaunchedEffect(state.changeCount) {
        if (state.changeCount > 0) onChanged()
    }
    val current = state.summary
    LaunchedEffect(state.loaded, current) {
        if (state.loaded && current == null) onBack()
    }

    Box(Modifier.fillMaxSize()) {
        YunianPage(title = current?.title.orEmpty(), listState = listState, onBack = onBack) {
            if (current != null) {
                item(key = "title") {
                    BasicText(
                        text = current.title.ifBlank { "未命名" },
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = YUNIAN_EDGE, end = YUNIAN_EDGE, top = 2.dp, bottom = 16.dp),
                        style = TextStyle(color = colors.label, fontSize = 28.sp, fontWeight = FontWeight.Bold),
                    )
                }
                item(key = "info") {
                    SumCard {
                        SumValueRow("时间", SummaryLabels.period(current), null)
                        SumLine()
                        SumValueRow("来源", MemoryLabels.sourceName(current.sourceApp), null)
                        SumLine()
                        SumValueRow("版本", if (state.edited) "人工确认" else "模型整理", null)
                    }
                }
                item(key = "text") {
                    Column {
                        Spacer(Modifier.height(14.dp))
                        SumCard {
                            BasicText(
                                text = state.shownText,
                                modifier = Modifier.padding(16.dp),
                                style = TextStyle(color = colors.label, fontSize = 16.sp, lineHeight = 24.sp),
                            )
                        }
                    }
                }
                if (state.events.isNotEmpty()) {
                    item(key = "events_title") { SumSectionTitle("引用的记忆") }
                    items(state.events, key = { it.id }) { record ->
                        EventRow(record) { onOpenMemory(record.id) }
                    }
                }
                item(key = "actions") {
                    Column {
                        Spacer(Modifier.height(24.dp))
                        SumCard {
                            SumActionRow("编辑", colors.accent) { dialog = 1 }
                            if (state.edited) {
                                SumLine()
                                SumActionRow("恢复到模型建议版本", colors.accent) { dialog = 2 }
                            }
                            SumLine()
                            SumActionRow("删除", colors.red) { dialog = 3 }
                        }
                    }
                }
            }
        }

        IosLongTextDialog(
            visible = dialog == 1,
            title = "编辑总结",
            text = state.shownText,
            maxLength = Int.MAX_VALUE,
            saveText = "保存",
            cancelText = "取消",
            resetText = null,
            onSave = { text ->
                dialog = 0
                state.save(text)
            },
            onReset = {},
            onDismiss = { dialog = 0 },
        )
        IosConfirmDialog(
            visible = dialog == 2,
            title = "恢复到模型建议版本",
            message = "你改过的内容会被换掉",
            cancelText = "取消",
            confirmText = "恢复",
            destructive = true,
            onConfirm = {
                dialog = 0
                state.restore()
            },
            onDismiss = { dialog = 0 },
        )
        IosConfirmDialog(
            visible = dialog == 3,
            title = "删除总结",
            message = "删除后不能恢复",
            cancelText = "取消",
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                dialog = 0
                state.delete()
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

// 引用的记忆里的一行：一句摘要，下面是类型和发生时间
@Composable
private fun EventRow(record: MemoryRecordEntity, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = YUNIAN_EDGE, vertical = 11.dp)) {
            BasicText(
                text = record.summary.ifBlank { record.content },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.label, fontSize = 16.sp),
            )
            Spacer(Modifier.height(4.dp))
            BasicText(
                text = MemoryLabels.typeName(record.memoryType) + " · " + MemoryLabels.timeText(record),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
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
