package com.island.phone.app.preset

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.island.phone.IslandApplication
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.ui.control.IosSegmented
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

// 预设详情页：顶上一条两段切换「条目」「预览」，同一页内切换。
// 条目：拖动排序、点一行编辑、开关、新增；预览：真实拼出来的整段文字。
// 「记忆总结工具」的条目页多一条分组切换（聊天、相遇、栖迟），三组互相独立，切换后只显示那一组的条目。
// 导航栏见 PresetDetailBar：返回箭头和右上角圆底「⋯」左右对称，点标题改名。
// 「⋯」出苹果菜单：复制、导出、导入、恢复默认（记忆总结工具多一项「复制另一组作为起点」）；
// 选场景、选分组用操作表；选角色、选人设用居中选项；恢复默认用居中确认；输入类弹窗居中
@Composable
fun PresetDetailScreen(id: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember(id) { PresetDetailState(id, app, scope) }
    val tools = remember(id) { PresetListState(app.presetRepository, app.database.presetDao(), scope) }
    val colors = IslandTheme.colors

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var renameOn by remember { mutableStateOf(false) }
    var addOn by remember { mutableStateOf(false) }
    var restoreOn by remember { mutableStateOf(false) }
    var pick by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<PresetItemEntity?>(null) }
    var editOn by remember { mutableStateOf(false) }
    var wasImporting by remember { mutableStateOf(false) }

    LaunchedEffect(id) { state.reload() }
    LaunchedEffect(state.missing) { if (state.missing) onBack() }
    // 导入结束后通知首页重新读一遍
    LaunchedEffect(tools.importing) {
        if (wasImporting && !tools.importing) PresetRevision.bump()
        wasImporting = tools.importing
    }

    val importPick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) tools.startImport(context, uri)
    }
    val exportPick = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val target = tools.exportId
        if (uri != null && target != null) tools.writeExport(context, uri, target)
        tools.exportId = null
    }

    val profile = state.profile

    Box(Modifier.fillMaxSize().background(colors.groupedBackground)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            PresetDetailBar(
                title = profile?.name.orEmpty(),
                onBack = onBack,
                onTitleClick = { if (profile != null) renameOn = true },
                onDots = { menu = true },
            )
            Box(Modifier.padding(horizontal = PresetEdge, vertical = 8.dp)) {
                IosSegmented(options = listOf("条目", "预览"), selected = tab, onSelect = { tab = it })
            }
            if (tab == 0 && state.groups.isNotEmpty()) {
                Box(Modifier.padding(start = PresetEdge, end = PresetEdge, bottom = 4.dp)) {
                    IosSegmented(
                        options = state.groups.map { it.second },
                        selected = state.groupIndex,
                        onSelect = { index -> state.pickTask(state.groups[index].first) },
                    )
                }
            }
            if (tab == 0) {
                PresetItemListView(
                    items = state.shownItems,
                    onToggle = { item, on -> state.toggle(item, on) },
                    onTap = { item ->
                        editing = item
                        editOn = true
                        state.loadHistory(item.id)
                    },
                    onMove = { itemId, newIndex -> state.moveShown(itemId, newIndex) },
                    onAdd = { addOn = true },
                    modifier = Modifier.weight(1f),
                )
            } else {
                PresetPreviewView(
                    state = state,
                    onPickChar = { pick = 1 },
                    onPickPersona = { pick = 2 },
                    onPickTask = { pick = 3 },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        IosMenu(
            visible = menu,
            items = buildList {
                add(MenuItem("复制", MenuGlyph.COPY) { state.copy() })
                add(
                    MenuItem("导出", MenuGlyph.SHARE) {
                        if (profile != null) {
                            val safe = profile.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                            tools.exportId = profile.id
                            exportPick.launch("island-preset-$safe.json")
                        }
                    },
                )
                add(MenuItem("导入", MenuGlyph.SHARE) { importPick.launch(arrayOf("*/*")) })
                if (state.groups.isNotEmpty()) {
                    add(MenuItem("复制另一组作为起点", MenuGlyph.COPY) { pick = 4 })
                }
                add(MenuItem("恢复默认", MenuGlyph.RESET) { restoreOn = true })
            },
            onDismiss = { menu = false },
        )

        IosFormDialog(
            visible = renameOn,
            title = "预设名称",
            fields = listOf(FormField(label = "名称", maxLength = 30)),
            values = listOf(profile?.name.orEmpty()),
            saveText = "保存",
            cancelText = "取消",
            onSave = { v ->
                renameOn = false
                val text = v.firstOrNull().orEmpty().trim()
                if (text.isNotEmpty()) state.rename(text)
            },
            onDismiss = { renameOn = false },
        )

        IosFormDialog(
            visible = addOn,
            title = "新增条目",
            fields = listOf(FormField(label = "名称", maxLength = 40), FormField(label = "标题", maxLength = 60)),
            values = listOf("", ""),
            saveText = "新增",
            cancelText = "取消",
            onSave = { v ->
                addOn = false
                state.addItem(v.getOrElse(0) { "" }, v.getOrElse(1) { "" })
            },
            onDismiss = { addOn = false },
        )

        IosConfirmDialog(
            visible = restoreOn,
            title = "恢复「${profile?.name.orEmpty()}」的默认内容",
            cancelText = "取消",
            confirmText = "恢复",
            destructive = true,
            onConfirm = {
                restoreOn = false
                state.restoreAll()
            },
            onDismiss = { restoreOn = false },
        )

        IosChoiceDialog(
            visible = pick == 1,
            title = "测试角色",
            items = if (state.characters.isEmpty()) {
                listOf(ChoiceItem("还没有角色") { pick = 0 })
            } else {
                state.characters.map { c ->
                    ChoiceItem(c.name + if (c.isNpc) "（NPC）" else "", selected = c.id == state.charId) {
                        pick = 0
                        state.pickChar(c.id)
                    }
                }
            },
            cancelText = "取消",
            onDismiss = { pick = 0 },
        )

        IosChoiceDialog(
            visible = pick == 2,
            title = "用户人设",
            items = if (state.personas.isEmpty()) {
                listOf(ChoiceItem("还没有人设") { pick = 0 })
            } else {
                state.personas.map { p ->
                    ChoiceItem(p.name, selected = p.id == state.personaId) {
                        pick = 0
                        state.pickPersona(p.id)
                    }
                }
            },
            cancelText = "取消",
            onDismiss = { pick = 0 },
        )

        IosActionSheet(
            visible = pick == 3,
            actions = state.tasks.map { (key, label) ->
                SheetAction(label, selected = key == state.taskKey) {
                    pick = 0
                    state.pickTask(key)
                }
            },
            cancelText = "取消",
            onDismiss = { pick = 0 },
        )

        IosActionSheet(
            visible = pick == 4,
            actions = state.groups.filter { it.first != state.taskKey }.map { (key, label) ->
                SheetAction(label) {
                    pick = 0
                    state.copyGroupFrom(key)
                }
            },
            cancelText = "取消",
            onDismiss = { pick = 0 },
        )

        PresetItemEditDialog(
            visible = editOn,
            item = editing,
            history = state.history,
            onSave = { edit ->
                editOn = false
                editing?.let { state.saveItem(it.id, edit) }
            },
            onRestoreDefault = {
                editOn = false
                editing?.let { state.restoreItemDefault(it.id) }
            },
            onRestoreVersion = { versionId ->
                editOn = false
                editing?.let { state.restoreVersion(it.id, versionId) }
            },
            onDelete = {
                editOn = false
                editing?.let { state.deleteItem(it.id) }
            },
            onDismiss = { editOn = false },
        )

        IosAlertDialog(
            visible = tools.importing,
            title = "正在导入",
            message = if (tools.importPercent > 0) "已读取 ${tools.importPercent}%" else "请稍等",
            okText = "取消",
            onDismiss = { tools.cancelImport() },
        )

        IosAlertDialog(
            visible = tools.importFailed,
            title = "导入失败",
            message = "这不是岛屿机的预设文件",
            okText = "好",
            onDismiss = { tools.importFailed = false },
        )

        IosToast(visible = state.toastOn, text = state.toastText, onDismiss = { state.toastOn = false })
        IosToast(visible = tools.toastOn, text = tools.toastText, onDismiss = { tools.toastOn = false })
    }
}
