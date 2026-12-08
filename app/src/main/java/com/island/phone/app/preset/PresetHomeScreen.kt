package com.island.phone.app.preset

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.island.phone.IslandApplication
import com.island.phone.core.theme.IslandTheme
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosActionSheet
import com.island.phone.ui.dialog.IosAlertDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosFormDialog
import com.island.phone.ui.dialog.IosMenu
import com.island.phone.ui.dialog.IosToast
import com.island.phone.ui.dialog.MenuGlyph
import com.island.phone.ui.dialog.MenuItem
import com.island.phone.ui.dialog.SheetAction

// 预设 App 的首页，从主屏幕的「预设」图标进入。参照苹果「提醒事项」：
// 上面四张场景小卡（聊天、相遇、栖迟、记忆总结工具，每张显示这个场景有几套预设），点一张只看这个场景，再点一下回到全部；
// 下面是「我的预设」圆角列表，一套预设一行；点一行进详情页；长按或点「⋯」出操作表：设为使用中、复制、导出、恢复默认、删除（官方预设没有删除）。
// 右上角「＋」出菜单：新建、导入；新建先在操作表里选场景，再在居中的输入弹窗里起名字。删除和恢复默认是居中的确认弹窗。没有返回键，靠系统侧滑返回
@Composable
fun PresetHomeScreen(onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val context = LocalContext.current
    val colors = IslandTheme.colors
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember { PresetListState(app.presetRepository, app.database.presetDao(), scope) }
    val revision = PresetRevision.value.intValue

    var plusMenu by remember { mutableStateOf(false) }
    var scenePick by remember { mutableStateOf(false) }
    var nameDialog by remember { mutableStateOf(false) }
    var newScene by remember { mutableStateOf("") }

    // 点中的场景小卡；空表示显示全部
    var filter by remember { mutableStateOf<String?>(null) }

    // 长按的那一行；弹窗关闭动画里要用名字，所以名字和是否官方、是否使用中单独留一份
    var menuTarget by remember { mutableStateOf<PresetCardData?>(null) }
    var sheetVisible by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }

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
    val targetName = target?.profile?.name.orEmpty()

    Box(Modifier.fillMaxSize()) {
        PresetPage(
            title = "预设",
            trailing = { PresetPlusButton { plusMenu = true } },
        ) {
            PresetScenes.listed.chunked(2).forEach { pair ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PresetEdge)
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    pair.forEach { scene ->
                        PresetSceneCard(
                            scene = scene,
                            count = state.cards.count { it.profile.scene == scene },
                            selected = filter == scene,
                            onClick = { filter = if (filter == scene) null else scene },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }

            val current = filter
            val shown = state.cards.filter { current == null || it.profile.scene == current }
            PresetSectionTitle(if (current == null) "我的预设" else PresetScenes.label(current))
            if (shown.isNotEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PresetEdge)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.groupedCard),
                ) {
                    shown.forEachIndexed { index, data ->
                        PresetListRow(
                            data = data,
                            divider = index < shown.lastIndex,
                            onTap = { onOpen(data.profile.id) },
                            onMenu = {
                                menuTarget = data
                                sheetVisible = true
                            },
                        )
                    }
                }
            }
        }

        IosMenu(
            visible = plusMenu,
            items = listOf(
                MenuItem("新建", MenuGlyph.PEN) { scenePick = true },
                MenuItem("导入", MenuGlyph.SHARE) { importPick.launch(arrayOf("*/*")) },
            ),
            onDismiss = { plusMenu = false },
        )

        IosActionSheet(
            visible = scenePick,
            actions = PresetScenes.listed.map { scene ->
                SheetAction(PresetScenes.label(scene)) {
                    newScene = scene
                    scenePick = false
                    nameDialog = true
                }
            },
            cancelText = "取消",
            onDismiss = { scenePick = false },
        )

        IosFormDialog(
            visible = nameDialog,
            title = "新预设",
            fields = listOf(FormField(label = "名称", maxLength = 30)),
            values = listOf("新预设"),
            saveText = "新建",
            cancelText = "取消",
            onSave = { v ->
                val text = v.firstOrNull().orEmpty().trim()
                nameDialog = false
                if (text.isNotEmpty() && newScene.isNotEmpty()) state.create(newScene, text)
            },
            onDismiss = { nameDialog = false },
        )

        IosActionSheet(
            visible = sheetVisible,
            actions = buildList {
                if (target?.profile?.inUse != true) {
                    add(
                        SheetAction("设为使用中") {
                            sheetVisible = false
                            target?.let { state.setInUse(it.profile.id) }
                        },
                    )
                }
                add(
                    SheetAction("复制") {
                        sheetVisible = false
                        target?.let { state.copy(it.profile.id) }
                    },
                )
                add(
                    SheetAction("导出") {
                        sheetVisible = false
                        if (target != null) {
                            val safe = target.profile.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                            state.exportId = target.profile.id
                            exportPick.launch("island-preset-$safe.json")
                        }
                    },
                )
                add(
                    SheetAction("恢复默认") {
                        sheetVisible = false
                        confirmRestore = true
                    },
                )
                if (target?.profile?.official != true) {
                    add(
                        SheetAction("删除", destructive = true) {
                            sheetVisible = false
                            confirmDelete = true
                        },
                    )
                }
            },
            cancelText = "取消",
            onDismiss = { sheetVisible = false },
        )

        IosConfirmDialog(
            visible = confirmRestore,
            title = "恢复「$targetName」的默认内容",
            cancelText = "取消",
            confirmText = "恢复",
            destructive = true,
            onConfirm = {
                confirmRestore = false
                target?.let { state.restoreDefaults(it.profile.id) }
            },
            onDismiss = { confirmRestore = false },
        )

        IosConfirmDialog(
            visible = confirmDelete,
            title = "删除「$targetName」",
            cancelText = "取消",
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                confirmDelete = false
                target?.let { state.delete(it.profile.id) }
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
            message = "这不是岛屿机的预设文件",
            okText = "好",
            onDismiss = { state.importFailed = false },
        )

        IosToast(visible = state.toastOn, text = state.toastText, onDismiss = { state.toastOn = false })
    }
}
