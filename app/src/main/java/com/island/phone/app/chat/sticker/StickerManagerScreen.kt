package com.island.phone.app.chat.sticker

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.app.chat.ChatNavText
import com.island.phone.app.chat.conversation.input.InputGlyph
import com.island.phone.app.chat.conversation.input.InputGlyphIcon
import com.island.phone.app.settings.SettingsSwitchRow
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.sticker.StickerEntity
import com.island.phone.data.db.sticker.StickerGroupEntity
import com.island.phone.data.sticker.StickerRevision
import com.island.phone.ui.control.IosNavBackArrow
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosFormDialog
import kotlinx.coroutines.launch

private const val TAB_ALL = -1L

// 表情包管理页（P9-1d）：只从聊天 → 我 → 表情包进。
// 盖在整个页面上的一整页（不是单独路由），进出没有动画，左右滑动返回或点左上角箭头关闭。
// 上面一排分组（点一下切换，长按改名、排序、删除；「默认分组」固定存在，不能长按操作），中间四列宫格，底下「导入时识图」开关和工具条：导入文件、粘贴导入；
// 点「编辑」进入多选：全选（再点取消全选）、移动（几个）、删除（几个）；切换分组时选中的清空
@Composable
fun StickerManagerScreen(onClose: () -> Unit) {
    val colors = IslandTheme.colors
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val repo = app.stickerRepository
    val scope = rememberCoroutineScope()
    val revision = StickerRevision.value.intValue
    val recognizeOnImport by repo.recognizeOnImport.collectAsState(initial = false)

    var groups by remember { mutableStateOf<List<StickerGroupEntity>>(emptyList()) }
    var items by remember { mutableStateOf<List<StickerEntity>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(TAB_ALL) }
    var editing by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<Long>() }

    var menuSticker by remember { mutableStateOf<StickerEntity?>(null) }
    var renameSticker by remember { mutableStateOf<StickerEntity?>(null) }
    var moveIds by remember { mutableStateOf<List<Long>?>(null) }
    var deleteIds by remember { mutableStateOf<List<Long>?>(null) }
    var menuGroup by remember { mutableStateOf<StickerGroupEntity?>(null) }
    var renameGroup by remember { mutableStateOf<StickerGroupEntity?>(null) }
    var newGroup by remember { mutableStateOf(false) }
    var deleteGroup by remember { mutableStateOf<StickerGroupEntity?>(null) }
    var pasteGroup by remember { mutableStateOf<Long?>(null) }

    val cancelText = stringResource(R.string.sticker_cancel)
    val nameLabel = stringResource(R.string.sticker_name_label)
    val groupLabel = stringResource(R.string.sticker_group_name_label)
    val noneText = stringResource(R.string.sticker_tab_none)

    LaunchedEffect(revision) {
        groups = repo.groups()
        items = repo.all()
        loaded = true
        val alive = items.map { it.id }.toSet()
        selected.removeAll { it !in alive }
    }

    // 选中的分组被删掉了，回到「全部」
    val active = if (tab > 0 && groups.none { it.id == tab }) TAB_ALL else tab
    val shown = if (active == TAB_ALL) items else items.filter { it.groupId == active }
    val addGroupId = if (active > 0) active else 0L

    // 切到另一个分组时把选中的清空，免得删到看不见的表情包
    LaunchedEffect(active) { selected.clear() }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) repo.startImport(uri)
    }

    fun leaveEditing() {
        editing = false
        selected.clear()
    }

    BackHandler(enabled = true) {
        if (editing) leaveEditing() else onClose()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.groupedBackground)
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            // 导航栏
            Box(Modifier.fillMaxWidth().height(44.dp)) {
                IosNavBackArrow(onClick = onClose, modifier = Modifier.align(Alignment.CenterStart))
                BasicText(
                    text = stringResource(R.string.sticker_title),
                    modifier = Modifier.align(Alignment.Center),
                    style = TextStyle(color = colors.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
                )
                Box(Modifier.align(Alignment.CenterEnd)) {
                    ChatNavText(
                        text = stringResource(if (editing) R.string.sticker_done else R.string.sticker_edit),
                        enabled = items.isNotEmpty() || editing,
                        onClick = { if (editing) leaveEditing() else editing = true },
                    )
                }
            }

            // 分组一排
            LazyRow(
                Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "all") {
                    GroupChip(stringResource(R.string.sticker_tab_all), active == TAB_ALL, { tab = TAB_ALL }, null)
                }
                item(key = "none") {
                    GroupChip(noneText, active == 0L, { tab = 0L }, null)
                }
                items(groups, key = { it.id }) { g ->
                    GroupChip(g.name, active == g.id, { tab = g.id }, { menuGroup = g })
                }
                item(key = "new") {
                    GroupChip(stringResource(R.string.sticker_group_new), false, { newGroup = true }, null)
                }
            }

            // 宫格
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (loaded && shown.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        InputGlyphIcon(InputGlyph.Smile, colors.secondaryLabel.copy(alpha = 0.35f), Modifier.size(56.dp))
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(shown, key = { it.id }) { sticker ->
                            StickerCell(
                                sticker = sticker,
                                path = remember(sticker.fileName) { repo.pathOf(sticker) },
                                selected = sticker.id in selected,
                                editing = editing,
                                onTap = {
                                    if (editing) {
                                        if (sticker.id in selected) selected.remove(sticker.id) else selected.add(sticker.id)
                                    } else {
                                        menuSticker = sticker
                                    }
                                },
                                onLongPress = { if (!editing) menuSticker = sticker },
                            )
                        }
                    }
                }
            }

            // 导入时识图开关
            if (!editing) {
                Box(
                    Modifier
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.secondaryBackground),
                ) {
                    SettingsSwitchRow(
                        title = stringResource(R.string.sticker_recognize_on_import),
                        checked = recognizeOnImport,
                        divider = false,
                        onChange = { on -> scope.launch { repo.setRecognizeOnImport(on) } },
                    )
                }
            }

            // 底下工具条
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(colors.background)
                    .navigationBarsPadding()
                    .height(50.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (editing) {
                    val allSelected = shown.isNotEmpty() && shown.all { it.id in selected }
                    ToolbarButton(
                        text = stringResource(if (allSelected) R.string.sticker_select_none else R.string.sticker_select_all),
                        color = colors.accent,
                        enabled = shown.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (allSelected) {
                                selected.clear()
                            } else {
                                shown.forEach { if (it.id !in selected) selected.add(it.id) }
                            }
                        },
                    )
                    ToolbarButton(
                        text = stringResource(R.string.sticker_move_count, selected.size),
                        color = colors.accent,
                        enabled = selected.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        onClick = { moveIds = selected.toList() },
                    )
                    ToolbarButton(
                        text = stringResource(R.string.sticker_delete_count, selected.size),
                        color = colors.red,
                        enabled = selected.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        onClick = { deleteIds = selected.toList() },
                    )
                } else {
                    ToolbarButton(
                        text = stringResource(R.string.sticker_import_file),
                        color = colors.accent,
                        enabled = true,
                        modifier = Modifier.weight(1f),
                        onClick = { pickFile.launch(arrayOf("*/*")) },
                    )
                    ToolbarButton(
                        text = stringResource(R.string.sticker_paste_import),
                        color = colors.accent,
                        enabled = true,
                        modifier = Modifier.weight(1f),
                        onClick = { pasteGroup = addGroupId },
                    )
                }
            }
        }

        // 点一个表情包：改名、移动分组、删除
        val menuTarget = menuSticker
        IosChoiceDialog(
            visible = menuTarget != null,
            title = menuTarget?.name.orEmpty(),
            items = if (menuTarget == null) {
                emptyList()
            } else {
                listOf(
                    ChoiceItem(
                        title = stringResource(R.string.sticker_rename),
                        onClick = {
                            renameSticker = menuTarget
                            menuSticker = null
                        },
                    ),
                    ChoiceItem(
                        title = stringResource(R.string.sticker_move_group),
                        onClick = {
                            moveIds = listOf(menuTarget.id)
                            menuSticker = null
                        },
                    ),
                    ChoiceItem(
                        title = stringResource(R.string.sticker_delete),
                        onClick = {
                            deleteIds = listOf(menuTarget.id)
                            menuSticker = null
                        },
                    ),
                )
            },
            cancelText = cancelText,
            onDismiss = { menuSticker = null },
        )

        IosFormDialog(
            visible = renameSticker != null,
            title = stringResource(R.string.sticker_rename),
            fields = listOf(FormField(label = nameLabel, maxLength = 40)),
            values = listOf(renameSticker?.name.orEmpty()),
            saveText = stringResource(R.string.sticker_save),
            cancelText = cancelText,
            onSave = { values ->
                val target = renameSticker
                renameSticker = null
                if (target != null) scope.launch { repo.rename(target.id, values.firstOrNull().orEmpty()) }
            },
            onDismiss = { renameSticker = null },
        )

        // 移动到哪个分组
        IosChoiceDialog(
            visible = moveIds != null,
            title = stringResource(R.string.sticker_move_group),
            items = (listOf(0L to noneText) + groups.map { it.id to it.name }).map { (gid, label) ->
                ChoiceItem(
                    title = label,
                    onClick = {
                        val ids = moveIds.orEmpty()
                        moveIds = null
                        scope.launch { repo.move(ids, gid) }
                        leaveEditing()
                    },
                )
            },
            cancelText = cancelText,
            onDismiss = { moveIds = null },
        )

        IosConfirmDialog(
            visible = deleteIds != null,
            title = stringResource(R.string.sticker_delete_confirm, deleteIds?.size ?: 0),
            cancelText = cancelText,
            confirmText = stringResource(R.string.sticker_delete),
            onConfirm = {
                val ids = deleteIds.orEmpty()
                deleteIds = null
                scope.launch { repo.delete(ids) }
                leaveEditing()
            },
            onDismiss = { deleteIds = null },
            destructive = true,
        )

        // 长按分组：改名、左移、右移、删除
        val groupTarget = menuGroup
        IosChoiceDialog(
            visible = groupTarget != null,
            title = groupTarget?.name.orEmpty(),
            items = if (groupTarget == null) {
                emptyList()
            } else {
                listOf(
                    ChoiceItem(
                        title = stringResource(R.string.sticker_rename),
                        onClick = {
                            renameGroup = groupTarget
                            menuGroup = null
                        },
                    ),
                    ChoiceItem(
                        title = stringResource(R.string.sticker_group_left),
                        onClick = {
                            menuGroup = null
                            scope.launch { repo.moveGroup(groupTarget.id, -1) }
                        },
                    ),
                    ChoiceItem(
                        title = stringResource(R.string.sticker_group_right),
                        onClick = {
                            menuGroup = null
                            scope.launch { repo.moveGroup(groupTarget.id, 1) }
                        },
                    ),
                    ChoiceItem(
                        title = stringResource(R.string.sticker_group_delete),
                        onClick = {
                            deleteGroup = groupTarget
                            menuGroup = null
                        },
                    ),
                )
            },
            cancelText = cancelText,
            onDismiss = { menuGroup = null },
        )

        IosFormDialog(
            visible = renameGroup != null,
            title = stringResource(R.string.sticker_group_rename),
            fields = listOf(FormField(label = groupLabel, maxLength = 24)),
            values = listOf(renameGroup?.name.orEmpty()),
            saveText = stringResource(R.string.sticker_save),
            cancelText = cancelText,
            onSave = { values ->
                val target = renameGroup
                renameGroup = null
                if (target != null) scope.launch { repo.renameGroup(target.id, values.firstOrNull().orEmpty()) }
            },
            onDismiss = { renameGroup = null },
        )

        IosFormDialog(
            visible = newGroup,
            title = stringResource(R.string.sticker_group_new),
            fields = listOf(FormField(label = groupLabel, maxLength = 24)),
            values = listOf(""),
            saveText = stringResource(R.string.sticker_save),
            cancelText = cancelText,
            onSave = { values ->
                newGroup = false
                scope.launch {
                    val id = repo.addGroup(values.firstOrNull().orEmpty())
                    if (id > 0) tab = id
                }
            },
            onDismiss = { newGroup = false },
        )

        IosConfirmDialog(
            visible = deleteGroup != null,
            title = stringResource(R.string.sticker_group_delete_confirm, deleteGroup?.name.orEmpty()),
            cancelText = cancelText,
            confirmText = stringResource(R.string.sticker_delete),
            onConfirm = {
                val target = deleteGroup
                deleteGroup = null
                if (target != null) scope.launch { repo.deleteGroup(target.id) }
            },
            onDismiss = { deleteGroup = null },
            destructive = true,
        )

        StickerPasteDialog(groupId = pasteGroup, onClose = { pasteGroup = null })
        StickerImportHost(repo)
    }
}

@Composable
private fun GroupChip(text: String, active: Boolean, onTap: () -> Unit, onLongPress: (() -> Unit)?) {
    val colors = IslandTheme.colors
    val tap by rememberUpdatedState(onTap)
    val long by rememberUpdatedState(onLongPress)
    Box(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (active) colors.accent else colors.fill)
            .pointerInput(Unit) {
                detectTapGestures(onTap = { tap() }, onLongPress = { long?.invoke() })
            }
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        BasicText(
            text = text,
            maxLines = 1,
            style = TextStyle(
                color = if (active) Color.White else colors.label,
                fontSize = 15.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
    }
}

@Composable
private fun StickerCell(
    sticker: StickerEntity,
    path: String,
    selected: Boolean,
    editing: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    val colors = IslandTheme.colors
    val tap by rememberUpdatedState(onTap)
    val long by rememberUpdatedState(onLongPress)
    Column(
        Modifier.pointerInput(sticker.id) {
            detectTapGestures(onTap = { tap() }, onLongPress = { long() })
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.secondaryBackground)
                .padding(6.dp),
            contentAlignment = Alignment.Center,
        ) {
            StickerThumb(path = path, targetSize = 96.dp, modifier = Modifier.fillMaxSize())
            if (editing) {
                SelectDot(selected, Modifier.align(Alignment.TopEnd))
            }
        }
        Spacer(Modifier.height(4.dp))
        BasicText(
            text = sticker.name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
            style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp, textAlign = TextAlign.Center),
        )
    }
}

// 编辑模式里右上角的圆圈：选中是蓝底白对勾，没选中是空心圈
@Composable
private fun SelectDot(selected: Boolean, modifier: Modifier) {
    val colors = IslandTheme.colors
    Box(
        modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(if (selected) colors.accent else colors.background.copy(alpha = 0.7f))
            .border(1.5.dp, if (selected) colors.accent else colors.gray3, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Canvas(Modifier.size(12.dp)) {
                val path = Path().apply {
                    moveTo(size.width * 0.08f, size.height * 0.55f)
                    lineTo(size.width * 0.4f, size.height * 0.85f)
                    lineTo(size.width * 0.92f, size.height * 0.15f)
                }
                drawPath(
                    path = path,
                    color = Color.White,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}

@Composable
private fun ToolbarButton(
    text: String,
    color: Color,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val tap by rememberUpdatedState(onClick)
    Box(
        modifier
            .fillMaxSize()
            .alpha(if (enabled) 1f else 0.4f)
            .pointerInput(enabled) {
                if (enabled) detectTapGestures(onTap = { tap() })
            },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            style = TextStyle(color = color, fontSize = 17.sp, fontWeight = FontWeight.Normal),
        )
    }
}
