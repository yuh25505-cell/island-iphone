package com.island.phone.app.chat.sticker

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.data.db.sticker.StickerEntity
import com.island.phone.data.db.sticker.StickerGroupEntity
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosFormDialog
import kotlinx.coroutines.launch

// 表情面板里长按一张表情包（P9-1d）：居中弹窗：改名、移动分组、删除；识图开着且这张还没有画面内容时多一项「重新识别」
@Composable
fun StickerItemMenu(target: StickerEntity?, onClose: () -> Unit) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val repo = app.stickerRepository
    val scope = rememberCoroutineScope()
    var renameTarget by remember { mutableStateOf<StickerEntity?>(null) }
    var moveTarget by remember { mutableStateOf<StickerEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<StickerEntity?>(null) }
    var groups by remember { mutableStateOf<List<StickerGroupEntity>>(emptyList()) }
    var canRecognize by remember { mutableStateOf(false) }
    val cancelText = stringResource(R.string.sticker_cancel)
    val noneText = stringResource(R.string.sticker_tab_none)
    val recognizeText = stringResource(R.string.sticker_recognize)

    LaunchedEffect(moveTarget) { if (moveTarget != null) groups = repo.groups() }
    LaunchedEffect(target) { if (target != null) canRecognize = repo.canRecognize() }

    IosChoiceDialog(
        visible = target != null,
        title = target?.name.orEmpty(),
        items = if (target == null) {
            emptyList()
        } else {
            listOfNotNull(
                ChoiceItem(
                    title = stringResource(R.string.sticker_rename),
                    onClick = {
                        renameTarget = target
                        onClose()
                    },
                ),
                ChoiceItem(
                    title = stringResource(R.string.sticker_move_group),
                    onClick = {
                        moveTarget = target
                        onClose()
                    },
                ),
                if (canRecognize && target.description.isEmpty()) {
                    ChoiceItem(
                        title = recognizeText,
                        onClick = {
                            repo.recognizeLater(target)
                            onClose()
                        },
                    )
                } else {
                    null
                },
                ChoiceItem(
                    title = stringResource(R.string.sticker_delete),
                    onClick = {
                        deleteTarget = target
                        onClose()
                    },
                ),
            )
        },
        cancelText = cancelText,
        onDismiss = onClose,
    )

    IosFormDialog(
        visible = renameTarget != null,
        title = stringResource(R.string.sticker_rename),
        fields = listOf(FormField(label = stringResource(R.string.sticker_name_label), maxLength = 40)),
        values = listOf(renameTarget?.name.orEmpty()),
        saveText = stringResource(R.string.sticker_save),
        cancelText = cancelText,
        onSave = { values ->
            val sticker = renameTarget
            renameTarget = null
            if (sticker != null) scope.launch { repo.rename(sticker.id, values.firstOrNull().orEmpty()) }
        },
        onDismiss = { renameTarget = null },
    )

    IosChoiceDialog(
        visible = moveTarget != null,
        title = stringResource(R.string.sticker_move_group),
        items = (listOf(0L to noneText) + groups.map { it.id to it.name }).map { (gid, label) ->
            ChoiceItem(
                title = label,
                selected = moveTarget?.groupId == gid,
                onClick = {
                    val sticker = moveTarget
                    moveTarget = null
                    if (sticker != null) scope.launch { repo.move(listOf(sticker.id), gid) }
                },
            )
        },
        cancelText = cancelText,
        onDismiss = { moveTarget = null },
    )

    IosConfirmDialog(
        visible = deleteTarget != null,
        title = stringResource(R.string.sticker_delete_confirm, 1),
        cancelText = cancelText,
        confirmText = stringResource(R.string.sticker_delete),
        onConfirm = {
            val sticker = deleteTarget
            deleteTarget = null
            if (sticker != null) scope.launch { repo.delete(listOf(sticker.id)) }
        },
        onDismiss = { deleteTarget = null },
        destructive = true,
    )
}
