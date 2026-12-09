package com.island.phone.app.worldbook

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.app.settings.IosSwitch
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.worldbook.WorldbookEntryEntity
import com.island.phone.data.worldbook.WorldbookTransfer
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosFormDialog
import com.island.phone.ui.dialog.IosMenu
import com.island.phone.ui.dialog.IosToast
import com.island.phone.ui.dialog.MenuGlyph
import com.island.phone.ui.dialog.MenuItem
import kotlinx.coroutines.launch

// 一本世界书的详情页：大标题是书名，下面一张「启用」开关卡片，再下面是条目列表（不再有「使用情况」）。
// 右上角「搜索」和「⋯」：点搜索，条目列表最上面出现搜索条，再点一下收起并清空；「⋯」菜单：改名、导出、删除；右下「＋」新建条目；点一条打开居中的编辑弹窗。条目没有分类。
// 整页套世界书自己的淡灰色调（WorldbookTheme），编辑弹窗和别的弹窗也在里面
@Composable
fun WorldbookDetailScreen(id: Long, onBack: () -> Unit) {
    WorldbookTheme { WorldbookDetailBody(id, onBack) }
}

@Composable
private fun WorldbookDetailBody(id: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val transfer = remember { WorldbookTransfer(app.database) }
    val state = remember(id) {
        WorldbookDetailState(id, app.worldbookRepository, scope)
    }
    var roles by remember { mutableStateOf<List<CharacterEntity>>(emptyList()) }
    var names by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var searching by rememberSaveable { mutableStateOf(false) }

    var moreMenu by remember { mutableStateOf(false) }
    var renameDialog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    var editEntry by remember { mutableStateOf<WorldbookEntryEntity?>(null) }
    var editVisible by remember { mutableStateOf(false) }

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

    val colors = IslandTheme.colors
    val bookName = state.book?.name.orEmpty()
    val bookEnabled = state.book?.enabled ?: true

    fun newEntry() {
        editEntry = null
        editVisible = true
    }

    fun closeSearch() {
        searching = false
        state.search("")
    }

    Box(Modifier.fillMaxSize()) {
        WorldbookPage(
            title = bookName,
            largeTitle = true,
            onBack = onBack,
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WorldbookRoundSearch {
                        if (searching) closeSearch() else searching = true
                    }
                    WorldbookRoundDots { moreMenu = true }
                }
            },
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.secondaryBackground)
                    .height(52.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = "启用",
                    modifier = Modifier.weight(1f),
                    style = TextStyle(color = colors.label, fontSize = 17.sp),
                )
                IosSwitch(
                    checked = bookEnabled,
                    onChange = { on ->
                        scope.launch {
                            app.worldbookRepository.setBookEnabled(id, on)
                            WorldbookRevision.bump()
                            state.reload()
                        }
                    },
                )
            }
            Spacer(Modifier.height(16.dp))
            EntriesView(
                state = state,
                names = names,
                searching = searching,
                onEdit = {
                    editEntry = it
                    editVisible = true
                },
                onNew = { newEntry() },
            )
        }

        WorldbookFab(
            onClick = { newEntry() },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 20.dp, bottom = 20.dp),
        )

        WorldbookEntryEditor(
            visible = editVisible,
            entry = editEntry,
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

        IosToast(visible = state.toastOn, text = state.toastText, onDismiss = { state.toastOn = false })
    }
}
