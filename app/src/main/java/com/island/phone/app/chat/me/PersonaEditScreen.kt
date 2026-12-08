package com.island.phone.app.chat.me

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.app.chat.ChatCard
import com.island.phone.app.chat.ChatEditAvatar
import com.island.phone.app.chat.ChatEditPage
import com.island.phone.app.chat.ChatLinkRow
import com.island.phone.app.chat.ChatNameField
import com.island.phone.app.chat.ChatRevision
import com.island.phone.app.chat.PersonaImportLayer
import com.island.phone.app.chat.PersonaImportRequest
import com.island.phone.data.character.PersonaDraft
import com.island.phone.data.character.SaveResult
import com.island.phone.data.files.AvatarFiles
import com.island.phone.ui.dialog.IosActionSheet
import com.island.phone.ui.dialog.IosLongTextDialog
import com.island.phone.ui.dialog.SheetAction
import kotlinx.coroutines.launch
import java.io.File

// 头像文件的去留：选了新图但没保存就离开，要把新图删掉
private class PersonaAvatarHolder {
    var picked: String? = null
    var saved = false
}

// 我的人设编辑页（新建和编辑共用）：id 为 0 是新建。只有头像、名字、人设正文，没有 NPC 开关和关系设定。
// 编辑式页面：左上「取消」、右上「完成」，没有返回箭头。点头像出底部操作表（从相册选择、移除头像）；
// 改了内容没保存就想离开，底部操作表（放弃更改、继续编辑）。人设正文不限制字数，点一行在居中弹窗里编辑；从文件导入的按钮在那个弹窗里
@Composable
fun PersonaEditScreen(
    id: Long,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val repo = app.personaRepository
    val scope = rememberCoroutineScope()
    val holder = remember { PersonaAvatarHolder() }

    var original by remember { mutableStateOf(PersonaDraft(name = "")) }
    var draft by remember { mutableStateOf(PersonaDraft(name = "")) }
    var loaded by remember { mutableStateOf(id == 0L) }
    var nameTouched by remember { mutableStateOf(false) }
    var nameTaken by remember { mutableStateOf(false) }
    var editingBody by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var avatarSheet by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var importRequest by remember { mutableStateOf<PersonaImportRequest?>(null) }

    LaunchedEffect(id) {
        if (id != 0L) {
            val found = repo.get(id)
            if (found == null) {
                onBack()
            } else {
                val loadedDraft = PersonaDraft(name = found.name, avatarPath = found.avatarPath, body = found.body)
                original = loadedDraft
                draft = loadedDraft
                loaded = true
            }
        }
    }
    LaunchedEffect(draft.name, loaded) {
        nameTaken = loaded && draft.name.isNotBlank() && repo.nameTaken(draft.name, id)
    }
    DisposableEffect(Unit) {
        onDispose {
            val path = holder.picked
            if (!holder.saved && path != null) {
                runCatching { File(path).delete() }
            }
        }
    }

    val dirty = draft != original
    val nameEmpty = draft.name.isBlank()
    val nameInvalid = nameTaken || (nameTouched && nameEmpty)
    val canSave = loaded && !saving && !nameEmpty && !nameTaken && (id == 0L || dirty)
    val requestBack: () -> Unit = {
        if (dirty) confirmDiscard = true else onBack()
    }

    BackHandler(enabled = dirty && !confirmDiscard) { confirmDiscard = true }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val path = AvatarFiles.importAvatar(context, uri)
                if (path != null) {
                    holder.picked?.let { AvatarFiles.delete(it) }
                    holder.picked = path
                    draft = draft.copy(avatarPath = path)
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        ChatEditPage(
            title = stringResource(if (id == 0L) R.string.chat_title_new_persona else R.string.chat_title_edit_persona),
            cancelText = stringResource(R.string.chat_cancel),
            doneText = stringResource(R.string.chat_done),
            doneEnabled = canSave,
            onCancel = requestBack,
            onDone = {
                saving = true
                scope.launch {
                    val result = if (id == 0L) repo.create(draft) else repo.update(id, draft)
                    saving = false
                    when (result) {
                        is SaveResult.Saved -> {
                            holder.saved = true
                            ChatRevision.bumpPersonas()
                            onBack()
                        }
                        SaveResult.NameTaken -> nameTaken = true
                        SaveResult.NameEmpty -> nameTouched = true
                        SaveResult.NotFound -> onBack()
                    }
                }
            },
        ) {
            Spacer(Modifier.height(16.dp))
            ChatEditAvatar(
                source = draft.avatarPath.orEmpty(),
                name = draft.name,
                label = stringResource(R.string.chat_pick_avatar),
                onClick = { avatarSheet = true },
            )
            Spacer(Modifier.height(24.dp))

            ChatCard {
                ChatNameField(
                    value = draft.name,
                    placeholder = stringResource(R.string.chat_name),
                    invalid = nameInvalid,
                    onChange = {
                        nameTouched = true
                        draft = draft.copy(name = it.take(40))
                    },
                )
            }
            Spacer(Modifier.height(16.dp))

            ChatCard {
                ChatLinkRow(
                    title = stringResource(R.string.chat_row_persona),
                    value = draft.body.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim().take(14),
                    onClick = { editingBody = true },
                )
            }
        }

        IosLongTextDialog(
            visible = editingBody,
            title = stringResource(R.string.chat_row_persona),
            text = draft.body,
            maxLength = Int.MAX_VALUE,
            saveText = stringResource(R.string.chat_done),
            cancelText = stringResource(R.string.chat_cancel),
            resetText = null,
            onSave = { value ->
                draft = draft.copy(body = value)
                editingBody = false
            },
            onReset = {},
            onDismiss = { editingBody = false },
            importText = stringResource(R.string.chat_row_import),
            onImport = { current, apply -> importRequest = PersonaImportRequest(current, apply) },
        )

        PersonaImportLayer(
            request = importRequest,
            onStarted = { importRequest = null },
        )

        IosActionSheet(
            visible = avatarSheet,
            actions = buildList {
                add(
                    SheetAction("从相册选择") {
                        avatarSheet = false
                        picker.launch("image/*")
                    },
                )
                if (!draft.avatarPath.isNullOrEmpty()) {
                    add(
                        SheetAction("移除头像", destructive = true) {
                            avatarSheet = false
                            holder.picked?.let { AvatarFiles.delete(it) }
                            holder.picked = null
                            draft = draft.copy(avatarPath = null)
                        },
                    )
                }
            },
            cancelText = stringResource(R.string.chat_cancel),
            onDismiss = { avatarSheet = false },
        )

        IosActionSheet(
            visible = confirmDiscard,
            actions = listOf(
                SheetAction(stringResource(R.string.chat_discard), destructive = true) {
                    confirmDiscard = false
                    onBack()
                },
            ),
            cancelText = stringResource(R.string.chat_keep_editing),
            onDismiss = { confirmDiscard = false },
        )
    }
}
