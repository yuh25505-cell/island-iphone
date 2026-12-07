package com.island.phone.app.worldbook

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.app.settings.IosSwitch
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.worldbook.WorldbookCategoryEntity
import com.island.phone.data.db.worldbook.WorldbookEntryEntity
import com.island.phone.data.worldbook.WorldbookMountRepository
import com.island.phone.data.worldbook.WorldbookTransfer
import com.island.phone.ui.control.IosSegmented
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosActionSheet
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosFormDialog
import com.island.phone.ui.dialog.IosMenu
import com.island.phone.ui.dialog.IosToast
import com.island.phone.ui.dialog.MenuGlyph
import com.island.phone.ui.dialog.MenuItem
import com.island.phone.ui.dialog.SheetAction
import kotlinx.coroutines.launch

// 一本世界书的详情页：顶上是封面、书名、条目数、开关和「新建条目」，下面条目、分类、使用情况三个视图同页切换。
// 右上「⋯」菜单：改名、导出、删除；点一条打开居中的编辑弹窗；分类的操作和「条目移到哪里」用操作表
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
    val bookEnabled = state.book?.enabled ?: true
    val catName = catTarget?.name.orEmpty()
    val catCount = state.sections.firstOrNull { it.categoryId == catTarget?.id }?.total ?: 0

    fun newEntry() {
        editEntry = null
        editVisible = true
    }

    Box(Modifier.fillMaxSize()) {
        WorldbookPage(
            title = bookName,
            largeTitle = false,
            onBack = onBack,
            fadeTitleAfter = 120f,
            trailing = { WorldbookRoundDots { moreMenu = true } },
        ) {
            DetailHeader(
                name = bookName,
                bookId = id,
                count = state.totalEntries,
                enabled = bookEnabled,
                onToggle = { on ->
                    scope.launch {
                        app.worldbookRepository.setBookEnabled(id, on)
                        WorldbookRevision.bump()
                        state.reload()
                    }
                },
                onNew = { newEntry() },
            )
            Box(Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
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
                    onNew = { newEntry() },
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
                onClick = { newEntry() },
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

        IosMenu(
            visible = moreMenu,
            items = listOf(
                MenuItem("改名", MenuGlyph.PEN) { renameDialog = true },
                MenuItem("导出", MenuGlyph.SHARE) {
                    val safe = bookName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    exportPick.launch("$safe.json")
                },
                MenuItem("删除", MenuGlyph.TRASH, destructive = true) { confirmDelete = true },
            ),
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

        IosActionSheet(
            visible = catMenu,
            actions = listOf(
                SheetAction("改名") {
                    catMenu = false
                    catRenameDialog = true
                },
                SheetAction("删除", destructive = true) {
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

        IosActionSheet(
            visible = catMoveDialog,
            actions = buildList {
                state.categories.filter { it.id != catTarget?.id }.forEach { other ->
                    add(
                        SheetAction("条目移到「${other.name}」") {
                            catMoveDialog = false
                            catTarget?.let { state.deleteCategory(it.id, other.id, false) }
                        },
                    )
                }
                add(
                    SheetAction("条目移到「没分类」") {
                        catMoveDialog = false
                        catTarget?.let { state.deleteCategory(it.id, null, false) }
                    },
                )
                add(
                    SheetAction("连 $catCount 条一起删除", destructive = true) {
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

// 详情页最上面：小封面、书名、条目数、开关、「新建条目」
@Composable
private fun DetailHeader(
    name: String,
    bookId: Long,
    count: Int,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onNew: () -> Unit,
) {
    val colors = IslandTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 20.dp),
    ) {
        WorldbookCover(
            name = name,
            color = bookColor(bookId),
            dimmed = !enabled,
            compact = true,
            modifier = Modifier.width(96.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                text = name,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.label, fontSize = 24.sp, fontWeight = FontWeight.Bold),
            )
            Spacer(Modifier.height(4.dp))
            BasicText(
                text = "$count 条",
                style = TextStyle(color = colors.secondaryLabel, fontSize = 15.sp),
            )
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                WorldbookPill("新建条目", onNew)
                Spacer(Modifier.weight(1f))
                IosSwitch(checked = enabled, onChange = onToggle)
            }
        }
    }
}
