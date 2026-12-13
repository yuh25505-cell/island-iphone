package com.island.phone.app.chat.conversation.input

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.app.chat.sticker.StickerPlusMenu
import com.island.phone.app.chat.sticker.StickerThumb
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.sticker.StickerEntity
import com.island.phone.data.db.sticker.StickerGroupEntity
import com.island.phone.data.sticker.StickerRevision
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import kotlinx.coroutines.launch

private const val TAB_RECENT = -2L
private const val TAB_ALL = -1L
private const val RECENT_LIMIT = 30

// 表情面板（P9-1d）：上面一排横向分组标签（最近、全部、默认分组、各个分组，长按分组出「改名、删除分组」，默认分组不能长按）、「选择」、最右边的「＋」（点开下拉菜单：导入文件、粘贴导入）；
// 中间五列宫格，每张下面显示名字，点一张直接发出去，长按一张出改名、移动分组、删除；
// 点「选择」进入多选：点一张选中/取消，底下三个按钮：全选（再点取消全选）、移动（一次挑分组把选中的全挤过去）、删除（确认后删除选中的）。切换标签时选中的会清空
@Composable
fun EmojiPanel(
    onPick: (StickerEntity) -> Unit,
    onImportFile: () -> Unit,
    onPasteImport: (groupId: Long) -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (StickerEntity) -> Unit = {},
    onGroupLongPress: (StickerGroupEntity) -> Unit = {},
) {
    val colors = IslandTheme.colors
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val repo = app.stickerRepository
    val scope = rememberCoroutineScope()
    val revision = StickerRevision.value.intValue
    var groups by remember { mutableStateOf<List<StickerGroupEntity>>(emptyList()) }
    var items by remember { mutableStateOf<List<StickerEntity>>(emptyList()) }
    var tab by rememberSaveable { mutableStateOf(TAB_RECENT) }
    var plusMenu by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    var movePicking by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<Long>() }
    val pick by rememberUpdatedState(onPick)
    val long by rememberUpdatedState(onLongPress)
    val groupLong by rememberUpdatedState(onGroupLongPress)
    val cellTap by rememberUpdatedState<(StickerEntity) -> Unit> { sticker ->
        if (selecting) {
            if (sticker.id in selected) selected.remove(sticker.id) else selected.add(sticker.id)
        } else {
            pick(sticker)
        }
    }

    LaunchedEffect(revision) {
        groups = repo.groups()
        items = repo.all()
        val alive = items.map { it.id }.toSet()
        selected.removeAll { it !in alive }
    }

    val active = if (tab > 0 && groups.none { it.id == tab }) TAB_ALL else tab
    val shown = when (active) {
        TAB_RECENT -> items.filter { it.lastUsedAt > 0 }.sortedByDescending { it.lastUsedAt }.take(RECENT_LIMIT)
        TAB_ALL -> items
        else -> items.filter { it.groupId == active }
    }

    // 切到另一个标签时把选中的清空，免得删掉看不见的表情包
    LaunchedEffect(active) { selected.clear() }

    fun leaveSelecting() {
        selecting = false
        selected.clear()
    }

    Box(modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                LazyRow(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 6.dp)) {
                    item(key = "recent") {
                        PanelTab(stringResource(R.string.sticker_tab_recent), active == TAB_RECENT, { tab = TAB_RECENT })
                    }
                    item(key = "all") {
                        PanelTab(stringResource(R.string.sticker_tab_all), active == TAB_ALL, { tab = TAB_ALL })
                    }
                    item(key = "none") {
                        PanelTab(stringResource(R.string.sticker_tab_none), active == 0L, { tab = 0L })
                    }
                    items(groups, key = { it.id }) { g ->
                        PanelTab(g.name, active == g.id, { tab = g.id }, { groupLong(g) })
                    }
                }
                Box(
                    Modifier
                        .height(40.dp)
                        .alpha(if (shown.isEmpty() && !selecting) 0.4f else 1f)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            if (selecting) leaveSelecting() else if (shown.isNotEmpty()) selecting = true
                        }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = stringResource(if (selecting) R.string.sticker_done else R.string.sticker_select),
                        maxLines = 1,
                        style = TextStyle(color = colors.accent, fontSize = 15.sp),
                    )
                }
                Box(
                    Modifier
                        .size(40.dp)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            if (!selecting) plusMenu = true
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val tint = if (selecting) colors.secondaryLabel.copy(alpha = 0.4f) else colors.accent
                    Canvas(Modifier.size(18.dp)) {
                        val stroke = 2.dp.toPx()
                        drawLine(tint, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), stroke, StrokeCap.Round)
                        drawLine(tint, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), stroke, StrokeCap.Round)
                    }
                    if (plusMenu) {
                        StickerPlusMenu(
                            onDismiss = { plusMenu = false },
                            onImportFile = {
                                plusMenu = false
                                onImportFile()
                            },
                            onPasteImport = {
                                plusMenu = false
                                onPasteImport(if (active > 0) active else 0L)
                            },
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (shown.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        InputGlyphIcon(InputGlyph.Smile, colors.secondaryLabel.copy(alpha = 0.35f), Modifier.size(56.dp))
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(5),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 8.dp,
                            end = 8.dp,
                            top = 6.dp,
                            bottom = if (selecting) 56.dp else 12.dp,
                        ),
                    ) {
                        items(shown, key = { it.id }) { sticker ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 3.dp, vertical = 3.dp)
                                    .pointerInput(sticker.id) {
                                        detectTapGestures(
                                            onTap = { cellTap(sticker) },
                                            onLongPress = { if (!selecting) long(sticker) },
                                        )
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(Modifier.fillMaxWidth().aspectRatio(1f).padding(3.dp)) {
                                    StickerThumb(
                                        path = remember(sticker.fileName) { repo.pathOf(sticker) },
                                        targetSize = 64.dp,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    if (selecting) {
                                        PanelSelectDot(sticker.id in selected, Modifier.align(Alignment.TopEnd))
                                    }
                                }
                                BasicText(
                                    text = sticker.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth(),
                                    style = TextStyle(
                                        color = colors.secondaryLabel,
                                        fontSize = 11.sp,
                                        textAlign = TextAlign.Center,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (selecting) {
            val allSelected = shown.isNotEmpty() && shown.all { it.id in selected }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(colors.background)) {
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
                Row(Modifier.fillMaxWidth().height(44.dp)) {
                    PanelBarButton(
                        text = stringResource(if (allSelected) R.string.sticker_select_none else R.string.sticker_select_all),
                        color = colors.accent,
                        enabled = shown.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        onTap = {
                            if (allSelected) {
                                selected.clear()
                            } else {
                                shown.forEach { if (it.id !in selected) selected.add(it.id) }
                            }
                        },
                    )
                    PanelBarButton(
                        text = stringResource(R.string.sticker_move_count, selected.size),
                        color = colors.accent,
                        enabled = selected.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        onTap = { movePicking = true },
                    )
                    PanelBarButton(
                        text = stringResource(R.string.sticker_delete_count, selected.size),
                        color = colors.red,
                        enabled = selected.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        onTap = { deleting = true },
                    )
                }
            }
        }

        if (movePicking) {
            val noneText = stringResource(R.string.sticker_tab_none)
            val close = { movePicking = false }
            Dialog(
                onDismissRequest = close,
                properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
                IosChoiceDialog(
                    visible = true,
                    title = stringResource(R.string.sticker_move_group),
                    items = (listOf(0L to noneText) + groups.map { it.id to it.name }).map { (gid, label) ->
                        ChoiceItem(
                            title = label,
                            onClick = {
                                val ids = selected.toList()
                                movePicking = false
                                leaveSelecting()
                                scope.launch { repo.move(ids, gid) }
                            },
                        )
                    },
                    cancelText = stringResource(R.string.sticker_cancel),
                    onDismiss = close,
                )
            }
        }

        if (deleting) {
            val close = { deleting = false }
            Dialog(
                onDismissRequest = close,
                properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
                IosConfirmDialog(
                    visible = true,
                    title = stringResource(R.string.sticker_delete_confirm, selected.size),
                    cancelText = stringResource(R.string.sticker_cancel),
                    confirmText = stringResource(R.string.sticker_delete),
                    onConfirm = {
                        val ids = selected.toList()
                        deleting = false
                        leaveSelecting()
                        scope.launch { repo.delete(ids) }
                    },
                    onDismiss = close,
                    destructive = true,
                )
            }
        }
    }
}

// 多选时底部一排里的一个按钮，没有可点的内容时变淡、不响应
@Composable
private fun PanelBarButton(
    text: String,
    color: Color,
    enabled: Boolean,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tap by rememberUpdatedState(onTap)
    Box(
        modifier
            .fillMaxHeight()
            .alpha(if (enabled) 1f else 0.4f)
            .pointerInput(enabled) {
                if (enabled) detectTapGestures(onTap = { tap() })
            },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            maxLines = 1,
            style = TextStyle(color = color, fontSize = 17.sp),
        )
    }
}

@Composable
private fun PanelTab(text: String, active: Boolean, onClick: () -> Unit, onLongPress: (() -> Unit)? = null) {
    val colors = IslandTheme.colors
    val tap by rememberUpdatedState(onClick)
    val long by rememberUpdatedState(onLongPress)
    Box(
        Modifier
            .height(40.dp)
            .pointerInput(Unit) {
                detectTapGestures(onTap = { tap() }, onLongPress = { long?.invoke() })
            }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            maxLines = 1,
            style = TextStyle(
                color = if (active) colors.accent else colors.secondaryLabel,
                fontSize = 15.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
    }
}

// 多选时缩略图右上角的圆圈：选中是蓝底白对勾，没选中是空心圈
@Composable
private fun PanelSelectDot(selected: Boolean, modifier: Modifier) {
    val colors = IslandTheme.colors
    Box(
        modifier
            .size(18.dp)
            .clip(CircleShape)
            .background(if (selected) colors.accent else colors.background.copy(alpha = 0.7f))
            .border(1.5.dp, if (selected) colors.accent else colors.gray3, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Canvas(Modifier.size(10.dp)) {
                val path = Path().apply {
                    moveTo(size.width * 0.08f, size.height * 0.55f)
                    lineTo(size.width * 0.4f, size.height * 0.85f)
                    lineTo(size.width * 0.92f, size.height * 0.15f)
                }
                drawPath(
                    path = path,
                    color = Color.White,
                    style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}
