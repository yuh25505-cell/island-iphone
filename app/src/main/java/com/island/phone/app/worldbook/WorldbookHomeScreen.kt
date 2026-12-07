package com.island.phone.app.worldbook

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.app.chat.ChatPage
import com.island.phone.app.chat.ChatPlusButton
import com.island.phone.app.settings.IosSwitch
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.worldbook.WorldbookTransfer
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosAlertDialog
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosFormDialog
import com.island.phone.ui.dialog.IosToast

// 世界书 App 的首页，从主屏幕的「世界书」图标进入。
// 每本书一张卡片：图标、名称、条目数、总开关；点卡片进详情；长按出菜单：改名、复制、导出、删除。所有弹窗都是屏幕居中的
@Composable
fun WorldbookHomeScreen(onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember { WorldbookListState(app.worldbookRepository, WorldbookTransfer(app.database), scope) }
    val revision = WorldbookRevision.value.intValue

    var plusMenu by remember { mutableStateOf(false) }
    var newDialog by remember { mutableStateOf(false) }
    var menuTarget by remember { mutableStateOf<WorldbookCardData?>(null) }
    var menuVisible by remember { mutableStateOf(false) }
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

    Box(Modifier.fillMaxSize()) {
        ChatPage(
            title = "世界书",
            largeTitle = true,
            backText = "",
            onBack = onBack,
            trailing = { ChatPlusButton { plusMenu = true } },
        ) {
            if (state.loaded && state.cards.isEmpty()) {
                WorldbookEmptyState(buttonText = "新建世界书") { newDialog = true }
            } else {
                SettingsGroup {
                    state.cards.forEachIndexed { index, data ->
                        WorldbookBookRow(
                            data = data,
                            divider = index < state.cards.lastIndex,
                            onTap = { onOpen(data.book.id) },
                            onLongPress = {
                                menuTarget = data
                                menuVisible = true
                            },
                            onToggle = { on -> state.setEnabled(data.book.id, on) },
                        )
                    }
                }
            }
        }

        IosChoiceDialog(
            visible = plusMenu,
            title = "世界书",
            items = listOf(
                ChoiceItem("新建") {
                    plusMenu = false
                    newDialog = true
                },
                ChoiceItem("导入") {
                    plusMenu = false
                    importPick.launch(arrayOf("*/*"))
                },
            ),
            cancelText = "取消",
            onDismiss = { plusMenu = false },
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

        IosChoiceDialog(
            visible = menuVisible,
            title = targetName,
            items = listOf(
                ChoiceItem("改名") {
                    menuVisible = false
                    renameDialog = true
                },
                ChoiceItem("复制") {
                    menuVisible = false
                    target?.let { state.copy(it.book.id) }
                },
                ChoiceItem("导出") {
                    menuVisible = false
                    if (target != null) {
                        val safe = target.book.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                        state.exportId = target.book.id
                        exportPick.launch("island-worldbook-$safe.json")
                    }
                },
                ChoiceItem("删除") {
                    menuVisible = false
                    confirmDelete = true
                },
            ),
            cancelText = "取消",
            onDismiss = { menuVisible = false },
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
            message = "这不是岛屿机的世界书文件",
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

@Composable
private fun WorldbookBookRow(
    data: WorldbookCardData,
    divider: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val colors = IslandTheme.colors
    val tapNow by rememberUpdatedState(onTap)
    val longNow by rememberUpdatedState(onLongPress)
    Box(
        Modifier
            .fillMaxWidth()
            .pointerInput(data.book.id) {
                detectTapGestures(onTap = { tapNow() }, onLongPress = { longNow() })
            },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WorldbookTile()
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = data.book.name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = if (data.book.enabled) colors.label else colors.tertiaryLabel,
                        fontSize = 17.sp,
                    ),
                )
                Spacer(Modifier.height(2.dp))
                BasicText(
                    text = "${data.entryCount} 条",
                    maxLines = 1,
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
                )
            }
            Spacer(Modifier.width(8.dp))
            IosSwitch(checked = data.book.enabled, onChange = onToggle)
        }
        if (divider) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 64.dp)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(colors.separator),
            )
        }
    }
}
