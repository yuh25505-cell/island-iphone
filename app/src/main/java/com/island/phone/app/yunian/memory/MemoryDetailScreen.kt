package com.island.phone.app.yunian.memory

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.ai.memory.edit.MemoryEditor
import com.island.phone.ai.memory.merge.MemoryListCodec
import com.island.phone.app.yunian.YUNIAN_EDGE
import com.island.phone.app.yunian.YunianPage
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemoryType
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosLongTextDialog
import com.island.phone.ui.dialog.IosToast
import kotlin.math.roundToInt

// 屿年的记忆详情页（P8-2 上半）：正文、发生时间和依据、来源、涉及人物、重要性、可信度、关联记忆、状态；
// 底下「编辑」（正文、重要性、状态、类型）和「删除」；改过之后右上角出现「撤销」。
// 合并、拆分、改时间和人物放在后面一批
@Composable
fun MemoryDetailScreen(
    id: Long,
    onBack: () -> Unit,
    onOpenMemory: (Long) -> Unit,
    onChanged: () -> Unit,
) {
    val context = LocalContext.current
    val colors = IslandTheme.colors
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember(id) {
        val editor = MemoryEditor(app.database) { app.embeddingScheduler.kick() }
        MemoryDetailState(app.database, editor, id, scope, onChanged)
    }
    val listState = rememberLazyListState()
    // 0 没开，1 编辑菜单，2 重要性，3 状态，4 类型，5 改正文，6 删除确认
    var dialog by remember { mutableStateOf(0) }

    LaunchedEffect(id) { state.load() }
    LaunchedEffect(state.gone) { if (state.gone) onBack() }

    val record = state.record

    Box(Modifier.fillMaxSize()) {
        YunianPage(
            title = "记忆详情",
            listState = listState,
            onBack = onBack,
            trailing = { if (state.canUndo) UndoButton { state.undo() } },
        ) {
            if (state.loaded) {
                if (record == null) {
                    item(key = "missing") {
                        BasicText(
                            text = "这条记忆不存在了",
                            modifier = Modifier.fillMaxWidth().padding(top = 56.dp),
                            style = TextStyle(
                                color = colors.secondaryLabel,
                                fontSize = 16.sp,
                                textAlign = TextAlign.Center,
                            ),
                        )
                    }
                } else {
                    item(key = "head") {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = YUNIAN_EDGE, end = YUNIAN_EDGE, top = 2.dp, bottom = 18.dp),
                        ) {
                            BasicText(
                                text = MemoryLabels.typeName(record.memoryType) + " · " +
                                    MemoryLabels.statusName(record.status),
                                style = TextStyle(
                                    color = when (record.status) {
                                        MemoryStatus.PENDING -> colors.orange
                                        MemoryStatus.DISPUTED -> colors.red
                                        else -> colors.secondaryLabel
                                    },
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                            Spacer(Modifier.height(8.dp))
                            BasicText(
                                text = record.content,
                                style = TextStyle(color = colors.label, fontSize = 20.sp, lineHeight = 28.sp),
                            )
                        }
                    }
                    item(key = "info") {
                        InfoCard(infoRows(record, state.peopleNames))
                    }
                    if (state.sources.isNotEmpty()) {
                        item(key = "sources") {
                            Column {
                                SectionTitle("来源记录")
                                InfoCard(state.sources.map { it to "" })
                            }
                        }
                    }
                    if (state.related.isNotEmpty()) {
                        item(key = "related") {
                            Column {
                                SectionTitle("关联记忆")
                                RelatedCard(state.related, onOpenMemory)
                            }
                        }
                    }
                    item(key = "actions") {
                        Column {
                            Spacer(Modifier.height(24.dp))
                            ActionCard(onEdit = { dialog = 1 }, onDelete = { dialog = 6 })
                        }
                    }
                }
            }
        }

        IosChoiceDialog(
            visible = dialog == 1,
            title = "编辑",
            items = listOf(
                ChoiceItem("正文", selected = false) { dialog = 5 },
                ChoiceItem("重要性", selected = false) { dialog = 2 },
                ChoiceItem("状态", selected = false) { dialog = 3 },
                ChoiceItem("类型", selected = false) { dialog = 4 },
            ),
            cancelText = "取消",
            onDismiss = { dialog = 0 },
        )
        IosLongTextDialog(
            visible = dialog == 5,
            title = "正文",
            text = record?.content.orEmpty(),
            maxLength = 2000,
            saveText = "保存",
            cancelText = "取消",
            resetText = null,
            onSave = { text ->
                dialog = 0
                state.edit(MemoryEditor.Change(content = text))
            },
            onReset = {},
            onDismiss = { dialog = 0 },
        )
        IosChoiceDialog(
            visible = dialog == 2,
            title = "重要性",
            items = (1..5).map { n ->
                ChoiceItem(n.toString(), selected = record?.importance == n) {
                    dialog = 0
                    state.edit(MemoryEditor.Change(importance = n))
                }
            },
            cancelText = "取消",
            onDismiss = { dialog = 0 },
        )
        IosChoiceDialog(
            visible = dialog == 3,
            title = "状态",
            items = listOf(
                MemoryStatus.ACTIVE,
                MemoryStatus.PENDING,
                MemoryStatus.DISPUTED,
                MemoryStatus.ARCHIVED,
            ).map { value ->
                ChoiceItem(MemoryLabels.statusName(value), selected = record?.status == value) {
                    dialog = 0
                    state.edit(MemoryEditor.Change(status = value))
                }
            },
            cancelText = "取消",
            onDismiss = { dialog = 0 },
        )
        IosChoiceDialog(
            visible = dialog == 4,
            title = "类型",
            items = listOf(
                MemoryType.EVENT,
                MemoryType.SEMANTIC,
                MemoryType.COMMITMENT,
                MemoryType.MILESTONE,
                MemoryType.PREFERENCE,
                MemoryType.STATE,
            ).map { value ->
                ChoiceItem(MemoryLabels.typeName(value), selected = record?.memoryType == value) {
                    dialog = 0
                    state.edit(MemoryEditor.Change(memoryType = value))
                }
            },
            cancelText = "取消",
            onDismiss = { dialog = 0 },
        )
        IosConfirmDialog(
            visible = dialog == 6,
            title = "删除这条记忆",
            message = "正文、向量、关联和搜索索引会一起删除，不能恢复",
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

// 详情页上的信息行：没有内容的行不出现
private fun infoRows(r: MemoryRecordEntity, people: List<String>): List<Pair<String, String>> {
    val rows = ArrayList<Pair<String, String>>()
    rows.add("发生时间" to detailTimeText(r))
    basisText(r.timeBasis)?.let { rows.add("时间依据" to it) }
    rows.add("来源" to MemoryLabels.sourceName(r.sourceApp))
    if (people.isNotEmpty()) rows.add("涉及人物" to people.joinToString("、"))
    rows.add("重要性" to "${r.importance} / 5")
    rows.add("可信度" to "${(r.confidence * 100).roundToInt()}%")
    r.feeling?.takeIf { it.isNotBlank() }?.let { rows.add("感受" to it) }
    r.uncertainty?.takeIf { it.isNotBlank() }?.let { rows.add("不确定的地方" to it) }
    val commitment = MemoryListCodec.decode(r.commitmentData)
    if (commitment.isNotEmpty() && commitment[0].isNotBlank()) rows.add("约定内容" to commitment[0])
    if (commitment.size > 1 && commitment[1].isNotBlank()) rows.add("到期日" to commitment[1])
    if (r.editedByUser) rows.add("人工确认" to "是")
    return rows
}

@Composable
private fun SectionTitle(text: String) {
    val colors = IslandTheme.colors
    BasicText(
        text = text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = YUNIAN_EDGE + 16.dp, end = YUNIAN_EDGE, top = 22.dp, bottom = 6.dp),
        style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
    )
}

// 圆角卡片：左边名字、右边内容，行与行之间一条细线。右边是空的就只显示左边（来源记录用）
@Composable
private fun InfoCard(rows: List<Pair<String, String>>) {
    val colors = IslandTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = YUNIAN_EDGE)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.secondaryBackground),
    ) {
        rows.forEachIndexed { index, row ->
            if (index > 0) {
                Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(colors.separator))
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.Top,
            ) {
                if (row.second.isEmpty()) {
                    BasicText(
                        text = row.first,
                        modifier = Modifier.weight(1f),
                        style = TextStyle(color = colors.label, fontSize = 16.sp),
                    )
                } else {
                    BasicText(
                        text = row.first,
                        style = TextStyle(color = colors.label, fontSize = 16.sp),
                    )
                    Spacer(Modifier.width(16.dp))
                    BasicText(
                        text = row.second,
                        modifier = Modifier.weight(1f),
                        style = TextStyle(
                            color = colors.secondaryLabel,
                            fontSize = 16.sp,
                            textAlign = TextAlign.End,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun RelatedCard(items: List<RelatedMemory>, onOpen: (Long) -> Unit) {
    val colors = IslandTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = YUNIAN_EDGE)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.secondaryBackground),
    ) {
        items.forEachIndexed { index, item ->
            if (index > 0) {
                Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(colors.separator))
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onOpen(item.id) },
                    )
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = item.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                    style = TextStyle(color = colors.label, fontSize = 16.sp),
                )
                Spacer(Modifier.width(12.dp))
                BasicText(
                    text = item.kind,
                    maxLines = 1,
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 14.sp),
                )
            }
        }
    }
}

@Composable
private fun ActionCard(onEdit: () -> Unit, onDelete: () -> Unit) {
    val colors = IslandTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = YUNIAN_EDGE)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.secondaryBackground),
    ) {
        ActionRow("编辑", colors.accent, onEdit)
        Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(colors.separator))
        ActionRow("删除", colors.red, onDelete)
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
private fun UndoButton(onClick: () -> Unit) {
    val colors = IslandTheme.colors
    BasicText(
        text = "撤销",
        modifier = Modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 11.dp, vertical = 10.dp),
        style = TextStyle(color = colors.accent, fontSize = 17.sp),
    )
}
