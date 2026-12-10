package com.island.phone.app.chat.sticker

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.data.db.sticker.StickerGroupEntity
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosFormDialog
import com.island.phone.ui.dialog.IosLongTextDialog
import kotlinx.coroutines.launch

// 表情面板里长按分组标签：居中弹窗直接改名
@Composable
fun StickerGroupRenameDialog(target: StickerGroupEntity?, onClose: () -> Unit) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    IosFormDialog(
        visible = target != null,
        title = stringResource(R.string.sticker_group_rename),
        fields = listOf(FormField(label = stringResource(R.string.sticker_group_name_label), maxLength = 24)),
        values = listOf(target?.name.orEmpty()),
        saveText = stringResource(R.string.sticker_save),
        cancelText = stringResource(R.string.sticker_cancel),
        onSave = { values ->
            val group = target
            onClose()
            if (group != null) scope.launch { app.stickerRepository.renameGroup(group.id, values.firstOrNull().orEmpty()) }
        },
        onDismiss = onClose,
    )
}

// 粘贴导入：居中的多行输入框，一行一个「名字：网址」，导入到当前分组。groupId 为空表示弹窗没开
@Composable
fun StickerPasteDialog(groupId: Long?, onClose: () -> Unit) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    IosLongTextDialog(
        visible = groupId != null,
        title = stringResource(R.string.sticker_paste_import),
        text = "",
        maxLength = 200_000,
        saveText = stringResource(R.string.sticker_import_do),
        cancelText = stringResource(R.string.sticker_cancel),
        resetText = null,
        onSave = { text ->
            val group = groupId ?: 0L
            onClose()
            app.stickerRepository.startPasteImport(text, group)
        },
        onReset = {},
        onDismiss = onClose,
    )
}
