package com.island.phone.app.worldbook

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.island.phone.IslandApplication
import com.island.phone.app.chat.ChatPage
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.worldbook.WorldbookCategoryEntity
import com.island.phone.data.db.worldbook.WorldbookEntryEntity
import com.island.phone.data.worldbook.WorldbookMountRepository
import com.island.phone.data.worldbook.WorldbookTransfer
import com.island.phone.ui.control.IosSegmented
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosFormDialog
import com.island.phone.ui.dialog.IosToast
import kotlinx.coroutines.launch

// 一本世界书的详情页：条目、分类、使用情况三个视图，同页切换。
// 右上「⋯」：改名、导出、删除；条目视图右下角「＋」新建条目；点一条打开居中的编辑弹窗
@Composable
fun WorldbookDetailScreen(id: Long, onBack: () -> Unit, onJumpMount: () -> Unit) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val transfer = remember { WorldbookTransfer(app.database) }
    val state = remember(id) {
        WorldbookDetailState(id, app.worldbookRepository, WorldbookMountRepository(app.database), scope)
    }
    var roles by remember { mutableStateOf<List<CharacterEntity>>(emptyList()) }
    var names by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var tab by rememberSaveable { mutableStateOf(0) }

    var moreMenu by remember { mutableStateOf(false) }
    var renameDialog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    var editEntry by remember { mutableStateOf<WorldbookEntryEntity?>(null) }
    var editVisible by remember { mutableStateOf(false) }

    var catTarget by remember { mutableStateOf<WorldbookCategoryEntity?>(null) }
    var catMenu by remember { mutableStateOf(false) }
    var catNewDialog by remember { mutableStateOf(false) }
    var catRenameDialog by remember { mutableStateOf(false) }
    var catMoveDialog by remember { mutableStateOf(false) }
    var catConfirmAll by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        state.reload()
        val all = app.characterRepository.all()
        roles = all.filter { !it.isNpc }
        names = all.associate { it.id to it.name }
    }
    LaunchedEffect(state.missing) { if (state.missing) onBack() }

    val exportPick = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = writeWorldbookExport(context, transfer, uri, id)
                state.say(if (ok) "已导出" else "导出失败")
            }
        }
    }

    val bookName = state.book?.name.orEmpty()
    val catName = catTarget?.name.orEmpty()
    val catCount = state.sections.firstOrNull { it.categoryId == catTarget?.id }?.total ?: 0

    Box(Modifier.fillMaxSize()) {
        ChatPage(
            title = bookName,
            largeTitle = false,
            backText = "",
            onBack = onBack,
            trailing = { MoreDotsButton { moreMenu = true } },
        ) {
            Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                IosSegmented(
                    options = listOf("条目", "分类", "使用情况"),
                    selected = tab,
                    onSelect = { tab = it },
                )
            }
            when (tab) {
                0 -> EntriesView(
                    state = state,
                    names = names,
                    onEdit = {
                        editEntry = it
                        editVisible = true
                    },
                    onNew = {
                        editEntry = null
                        editVisible = true
                    },
                )
                1 -> CategoriesView(
                    state = state,
                    onTap = {
                        catTarget = it
                        catMenu = true
                    },
                    onNew = { catNewDialog = true },
                )
                else -> UsageView(
                    state = state,
                    names = names,
                    onTap = { mount ->
                        WorldbookNavHint.pending = WorldbookMountHint(mount.scene, mount.ownerType, mount.ownerId)
                        onJumpMount()
                    },
                )
            }
        }

        if (tab == 0) {
            WorldbookFab(
                onClick = {
                    editEntry = null
                    editVisible = true
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 20.dp, bottom = 20.dp),
            )
        }

        WorldbookEntryEditor(
            visible = editVisible,
            entry = editEntry,
            categories = state.categories,
            defaultCategoryId = null,
            roles = roles,
            onSave = { draft ->
                editVisible = false
                state.saveEntry(editEntry, draft)
            },
            onDelete = {
                editVisible = false
                editEntry?.let { state.deleteEntry(it.id) }
            },
            onDismiss = { editVisible = false },
        )

        IosChoiceDialog(
            visible = moreMenu,
            title = bookName,
            items = listOf(
                ChoiceItem("改名") {
                    moreMenu = false
                    renameDialog = true
                },
                ChoiceItem("导出") {
                    moreMenu = false
                    val safe = bookName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    exportPick.launch("island-worldbook-$safe.json")
                },
                ChoiceItem("删除") {
                    moreMenu = false
                    confirmDelete = true
                },
            ),
            cancelText = "取消",
            onDismiss = { moreMenu = false },
        )

        IosFormDialog(
            visible = renameDialog,
            title = "改名",
            fields = listOf(FormField(label = "名称", maxLength = 30)),
            values = listOf(bookName),
            saveText = "保存",
            cancelText = "取消",
            onSave = { v ->
                val text = v.firstOrNull().orEmpty().trim()
                renameDialog = false
                if (text.isNotEmpty()) state.renameBook(text)
            },
            onDismiss = { renameDialog = false },
        )

        IosConfirmDialog(
            visible = confirmDelete,
            title = "删除「$bookName」",
            cancelText = "取消",
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                confirmDelete = false
                state.deleteBook()
            },
            onDismiss = { confirmDelete = false },
        )

        IosChoiceDialog(
            visible = catMenu,
            title = catName,
            items = listOf(
                ChoiceItem("改名") {
                    catMenu = false
                    catRenameDialog = true
                },
                ChoiceItem("删除") {
                    catMenu = false
                    val target = catTarget
                    if (target != null) {
                        if (catCount == 0) state.deleteCategory(target.id, null, false) else catMoveDialog = true
                    }
                },
            ),
            cancelText = "取消",
            onDismiss = { catMenu = false },
        )

        IosFormDialog(
            visible = catNewDialog,
            title = "新分类",
            fields = listOf(FormField(label = "名称", maxLength = 20)),
            values = listOf(""),
            saveText = "新建",
            cancelText = "取消",
            onSave = { v ->
                val text = v.firstOrNull().orEmpty().trim()
                catNewDialog = false
                if (text.isNotEmpty()) state.addCategory(text)
            },
            onDismiss = { catNewDialog = false },
        )

        IosFormDialog(
            visible = catRenameDialog,
            title = "改名",
            fields = listOf(FormField(label = "名称", maxLength = 20)),
            values = listOf(catName),
            saveText = "保存",
            cancelText = "取消",
            onSave = { v ->
                val text = v.firstOrNull().orEmpty().trim()
                catRenameDialog = false
                val target = catTarget
                if (text.isNotEmpty() && target != null) state.renameCategory(target.id, text)
            },
            onDismiss = { catRenameDialog = false },
        )

        IosChoiceDialog(
            visible = catMoveDialog,
            title = "「$catName」里的 $catCount 条移到",
            items = buildList {
                state.categories.filter { it.id != catTarget?.id }.forEach { other ->
                    add(
                        ChoiceItem(other.name) {
                            catMoveDialog = false
                            catTarget?.let { state.deleteCategory(it.id, other.id, false) }
                        },
                    )
                }
                add(
                    ChoiceItem("没分类") {
                        catMoveDialog = false
                        catTarget?.let { state.deleteCategory(it.id, null, false) }
                    },
                )
                add(
                    ChoiceItem("连条目一起删除") {
                        catMoveDialog = false
                        catConfirmAll = true
                    },
                )
            },
            cancelText = "取消",
            onDismiss = { catMoveDialog = false },
        )

        IosConfirmDialog(
            visible = catConfirmAll,
            title = "连条目一起删除「$catName」",
            cancelText = "取消",
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                catConfirmAll = false
                catTarget?.let { state.deleteCategory(it.id, null, true) }
            },
            onDismiss = { catConfirmAll = false },
        )

        IosToast(visible = state.toastOn, text = state.toastText, onDismiss = { state.toastOn = false })
    }
}
