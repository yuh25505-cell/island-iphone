package com.island.phone.app.preset

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.island.phone.IslandApplication
import com.island.phone.app.chat.ChatPage
import com.island.phone.app.chat.ChatPlusButton
import com.island.phone.app.settings.SettingsGap
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosAlertDialog
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosFormDialog
import com.island.phone.ui.dialog.IosToast

// 预设 App 的首页，从主屏幕的「预设」图标进入。
// 每套预设一张卡片，按场景分组（聊天、相遇、栖迟、记忆总结工具）；右上角「＋」可以新建、导入；
// 点卡片或长按卡片出操作菜单：复制、导出、设为使用中、恢复默认、删除（官方预设没有删除）。所有弹窗都是屏幕居中的
@Composable
fun PresetHomeScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember { PresetListState(app.presetRepository, app.database.presetDao(), scope) }
    val revision = PresetRevision.value.intValue

    var plusMenu by remember { mutableStateOf(false) }
    var scenePick by remember { mutableStateOf(false) }
    var nameDialog by remember { mutableStateOf(false) }
    var newScene by remember { mutableStateOf("") }

    // 点中的那张卡片；弹窗关闭动画里要用名字，所以名字和是否官方、是否使用中单独留一份
    var menuTarget by remember { mutableStateOf<PresetCardData?>(null) }
    var menuVisible by remember { mutableStateOf(false) }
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
        ChatPage(
            title = "预设",
            largeTitle = true,
            backText = "",
            onBack = onBack,
            trailing = { ChatPlusButton { plusMenu = true } },
        ) {
            val scenes = PresetScenes.listed.filter { scene -> state.cards.any { it.profile.scene == scene } }
            scenes.forEachIndexed { sceneIndex, scene ->
                if (sceneIndex > 0) SettingsGap()
                val list = state.cards.filter { it.profile.scene == scene }
                SettingsGroup {
                    list.forEachIndexed { index, data ->
                        PresetCard(
                            data = data,
                            divider = index < list.lastIndex,
                            onTap = {
                                menuTarget = data
                                menuVisible = true
                            },
                            onLongPress = {
                                menuTarget = data
                                menuVisible = true
                            },
                        )
                    }
                }
            }
        }

        IosChoiceDialog(
            visible = plusMenu,
            title = "预设",
            items = listOf(
                ChoiceItem("新建") {
                    plusMenu = false
                    scenePick = true
                },
                ChoiceItem("导入") {
                    plusMenu = false
                    importPick.launch(arrayOf("*/*"))
                },
            ),
            cancelText = "取消",
            onDismiss = { plusMenu = false },
        )

        IosChoiceDialog(
            visible = scenePick,
            title = "选择场景",
            items = PresetScenes.listed.map { scene ->
                ChoiceItem(PresetScenes.label(scene)) {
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

        IosChoiceDialog(
            visible = menuVisible,
            title = targetName,
            items = buildList {
                add(
                    ChoiceItem("复制") {
                        menuVisible = false
                        target?.let { state.copy(it.profile.id) }
                    },
                )
                add(
                    ChoiceItem("导出") {
                        menuVisible = false
                        if (target != null) {
                            val safe = target.profile.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                            state.exportId = target.profile.id
                            exportPick.launch("island-preset-$safe.json")
                        }
                    },
                )
                add(
                    ChoiceItem("设为使用中", selected = target?.profile?.inUse == true) {
                        menuVisible = false
                        target?.let { state.setInUse(it.profile.id) }
                    },
                )
                add(
                    ChoiceItem("恢复默认") {
                        menuVisible = false
                        confirmRestore = true
                    },
                )
                if (target?.profile?.official != true) {
                    add(
                        ChoiceItem("删除") {
                            menuVisible = false
                            confirmDelete = true
                        },
                    )
                }
            },
            cancelText = "取消",
            onDismiss = { menuVisible = false },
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
