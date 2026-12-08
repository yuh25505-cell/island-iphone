package com.island.phone.app.worldbook

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.worldbook.WorldbookTransfer
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosActionSheet
import com.island.phone.ui.dialog.IosAlertDialog
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosFormDialog
import com.island.phone.ui.dialog.IosMenu
import com.island.phone.ui.dialog.IosToast
import com.island.phone.ui.dialog.MenuGlyph
import com.island.phone.ui.dialog.MenuItem
import com.island.phone.ui.dialog.SheetAction
import kotlinx.coroutines.launch

// 世界书 App 的首页：大标题、带放大镜的搜索框、分类胶囊，下面是一张淡灰圆角卡片，一本书一行（小封面、书名、条目数、「⋯」）。
// 小封面统一是淡蓝底，中间放书名的第一个字。
// 分类是给整本书分的。点一行进详情；长按或点「⋯」出操作表：开启或关闭、分类、改名、复制、导出、删除。
// 右上角「⋯」菜单：新建、导入。新建和改名是居中的输入弹窗，删除是居中的确认弹窗。
// 整页套世界书自己的淡灰色调（WorldbookTheme）
@Composable
fun WorldbookHomeScreen(onBack: () -> Unit, onOpen: (Long) -> Unit) {
    WorldbookTheme { WorldbookHomeBody(onBack, onOpen) }
}

@Composable
private fun WorldbookHomeBody(onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val context = LocalContext.current
    val colors = IslandTheme.colors
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember { WorldbookListState(app.worldbookRepository, WorldbookTransfer(app.database), scope) }
    val revision = WorldbookRevision.value.intValue

    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf<String?>(null) }
    var topMenu by remember { mutableStateOf(false) }
    var newDialog by remember { mutableStateOf(false) }
    var menuTarget by remember { mutableStateOf<WorldbookCardData?>(null) }
    var sheetVisible by remember { mutableStateOf(false) }
    var categoryPicking by remember { mutableStateOf(false) }
    var categoryDialog by remember { mutableStateOf(false) }
    var renameDialog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(revision) { state.reload() }

    val importPick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) state.startImport(context, uri)
    }
    val exportPick = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val id = state.exportId
        if (uri != null && id != null) state.writeExport(context, uri, id)
        state.exportId = null
    }

    val target = menuTarget
    val targetName = target?.book?.name.orEmpty()
    val categories = state.cards.map { it.book.category }.filter { it.isNotEmpty() }.distinct().sorted()
    val activeFilter = filter?.takeIf { it in categories }

    val assign: (String) -> Unit = { name ->
        val id = target?.book?.id
        if (id != null) {
            scope.launch {
                app.database.worldbookShelfDao().setCategory(id, name)
                WorldbookRevision.bump()
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        WorldbookPage(
            title = "世界书",
            largeTitle = true,
            onBack = onBack,
            trailing = { WorldbookRoundDots { topMenu = true } },
        ) {
            if (state.loaded && state.cards.isEmpty()) {
                WorldbookEmptyState(buttonText = "新建世界书") { newDialog = true }
            } else if (state.loaded) {
                WorldbookSearchField(query) { query = it }
                Spacer(Modifier.height(12.dp))
                if (categories.isNotEmpty()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        WorldbookChip("全部", activeFilter == null) { filter = null }
                        categories.forEach { name ->
                            WorldbookChip(name, activeFilter == name) { filter = name }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                val shown = state.cards
                    .filter { activeFilter == null || it.book.category == activeFilter }
                    .filter { it.book.name.contains(query.trim(), ignoreCase = true) }
                if (shown.isNotEmpty()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.secondaryBackground),
                    ) {
                        shown.forEachIndexed { index, data ->
                            key(data.book.id) {
                                WorldbookListRow(
                                    data = data,
                                    last = index == shown.lastIndex,
                                    onTap = { onOpen(data.book.id) },
                                    onMenu = {
                                        menuTarget = data
                                        sheetVisible = true
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        IosMenu(
            visible = topMenu,
            items = listOf(
                MenuItem("新建", MenuGlyph.PEN) { newDialog = true },
                MenuItem("导入", MenuGlyph.SHARE) { importPick.launch(arrayOf("*/*")) },
            ),
            onDismiss = { topMenu = false },
        )

        IosFormDialog(
            visible = newDialog,
            title = "新世界书",
            fields = listOf(FormField(label = "名称", maxLength = 30)),
            values = listOf("新世界书"),
            saveText = "新建",
            cancelText = "取消",
            onSave = { v ->
                val text = v.firstOrNull().orEmpty().trim()
                newDialog = false
                if (text.isNotEmpty()) state.create(text)
            },
            onDismiss = { newDialog = false },
        )

        IosActionSheet(
            visible = sheetVisible,
            actions = listOf(
                SheetAction(if (target?.book?.enabled == false) "开启" else "关闭") {
                    sheetVisible = false
                    target?.let { state.setEnabled(it.book.id, !it.book.enabled) }
                },
                SheetAction("分类") {
                    sheetVisible = false
                    categoryPicking = true
                },
                SheetAction("改名") {
                    sheetVisible = false
                    renameDialog = true
                },
                SheetAction("复制") {
                    sheetVisible = false
                    target?.let { state.copy(it.book.id) }
                },
                SheetAction("导出") {
                    sheetVisible = false
                    if (target != null) {
                        val safe = target.book.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                        state.exportId = target.book.id
                        exportPick.launch("$safe.json")
                    }
                },
                SheetAction("删除", destructive = true) {
                    sheetVisible = false
                    confirmDelete = true
                },
            ),
            cancelText = "取消",
            onDismiss = { sheetVisible = false },
        )

        val current = target?.book?.category.orEmpty()
        IosChoiceDialog(
            visible = categoryPicking,
            title = "分类",
            items = (listOf("") + categories).map { name ->
                ChoiceItem(name.ifEmpty { "未分类" }, selected = name == current) {
                    categoryPicking = false
                    assign(name)
                }
            } + ChoiceItem("新建分类", selected = false) {
                categoryPicking = false
                categoryDialog = true
            },
            cancelText = "取消",
            onDismiss = { categoryPicking = false },
        )

        IosFormDialog(
            visible = categoryDialog,
            title = "新建分类",
            fields = listOf(FormField(label = "名称", maxLength = 12)),
            values = listOf(""),
            saveText = "保存",
            cancelText = "取消",
            onSave = { v ->
                val text = v.firstOrNull().orEmpty().trim()
                categoryDialog = false
                if (text.isNotEmpty()) assign(text)
            },
            onDismiss = { categoryDialog = false },
        )

        IosFormDialog(
            visible = renameDialog,
            title = "改名",
            fields = listOf(FormField(label = "名称", maxLength = 30)),
            values = listOf(targetName),
            saveText = "保存",
            cancelText = "取消",
            onSave = { v ->
                val text = v.firstOrNull().orEmpty().trim()
                renameDialog = false
                if (text.isNotEmpty()) target?.let { state.rename(it.book.id, text) }
            },
            onDismiss = { renameDialog = false },
        )

        IosConfirmDialog(
            visible = confirmDelete,
            title = "删除「$targetName」",
            cancelText = "取消",
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                confirmDelete = false
                target?.let { state.delete(it.book.id) }
            },
            onDismiss = { confirmDelete = false },
        )

        IosAlertDialog(
            visible = state.importing,
            title = "正在导入",
            message = if (state.importPercent > 0) "已读取 ${state.importPercent}%" else "请稍等",
            okText = "取消",
            onDismiss = { state.cancelImport() },
        )

        IosAlertDialog(
            visible = state.importFailed,
            title = "导入失败",
            message = "没有读到世界书。请选 json 文件，或者装着 json 的 zip 压缩包",
            okText = "好",
            onDismiss = { state.importFailed = false },
        )

        IosAlertDialog(
            visible = state.resultOn,
            title = "导入完成",
            message = state.resultMessage,
            okText = "好",
            onDismiss = { state.resultOn = false },
        )

        IosToast(visible = state.toastOn, text = state.toastText, onDismiss = { state.toastOn = false })
    }
}

// 分类胶囊：选中的是淡蓝底蓝字，没选中的是淡灰底灰字
@Composable
private fun WorldbookChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = IslandTheme.colors
    Box(
        Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) colors.accent.copy(alpha = 0.14f) else colors.secondaryBackground)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            maxLines = 1,
            style = TextStyle(
                color = if (selected) colors.accent else colors.secondaryLabel,
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
    }
}

// 搜索框：淡灰底、左边一个放大镜
@Composable
private fun WorldbookSearchField(value: String, onChange: (String) -> Unit) {
    val colors = IslandTheme.colors
    val iconColor = colors.secondaryLabel
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.secondaryBackground)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(16.dp)) {
            val stroke = 1.8.dp.toPx()
            drawCircle(
                color = iconColor,
                radius = size.width * 0.33f,
                center = Offset(size.width * 0.42f, size.height * 0.42f),
                style = Stroke(width = stroke),
            )
            drawLine(
                color = iconColor,
                start = Offset(size.width * 0.66f, size.height * 0.66f),
                end = Offset(size.width * 0.92f, size.height * 0.92f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                BasicText(text = "搜索", style = TextStyle(color = colors.secondaryLabel, fontSize = 17.sp))
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = colors.label, fontSize = 17.sp),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// 书名的第一个字（按完整的字取，表情之类也不会被劈开）；名字是空的就用「书」
private fun coverInitial(name: String): String {
    val text = name.trim()
    if (text.isEmpty()) return "书"
    return String(Character.toChars(text.codePointAt(0))).uppercase()
}

// 一本书一行：小封面（淡蓝底加书脊，中间是书名的第一个字）、书名、下面一行条目数；关闭的书整行变淡，条目数位置写「已关闭」
@Composable
private fun WorldbookListRow(
    data: WorldbookCardData,
    last: Boolean,
    onTap: () -> Unit,
    onMenu: () -> Unit,
) {
    val colors = IslandTheme.colors
    val tapNow by rememberUpdatedState(onTap)
    val menuNow by rememberUpdatedState(onMenu)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(72.dp)
                .pointerInput(data.book.id) {
                    detectTapGestures(onTap = { tapNow() }, onLongPress = { menuNow() })
                }
                .padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(width = 40.dp, height = 54.dp)
                    .alpha(if (data.book.enabled) 1f else 0.35f)
                    .clip(RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp, topEnd = 6.dp, bottomEnd = 6.dp))
                    .background(colors.accent.copy(alpha = if (colors.isDark) 0.24f else 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .width(4.dp)
                        .background(colors.accent.copy(alpha = if (colors.isDark) 0.22f else 0.16f)),
                )
                BasicText(
                    text = coverInitial(data.book.name),
                    maxLines = 1,
                    style = TextStyle(color = colors.accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = data.book.name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = if (data.book.enabled) colors.label else colors.secondaryLabel,
                        fontSize = 17.sp,
                    ),
                )
                Spacer(Modifier.height(3.dp))
                BasicText(
                    text = if (data.book.enabled) "${data.entryCount} 条" else "已关闭",
                    maxLines = 1,
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
                )
            }
            WorldbookMiniDots(onClick = onMenu)
        }
        if (!last) {
            Box(Modifier.padding(start = 66.dp).fillMaxWidth().height(0.5.dp).background(colors.separator))
        }
    }
}
