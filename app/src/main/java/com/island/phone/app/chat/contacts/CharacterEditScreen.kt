package com.island.phone.app.chat.contacts

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.app.chat.ChatNavText
import com.island.phone.app.chat.ChatPage
import com.island.phone.app.chat.ChatRevision
import com.island.phone.app.chat.PersonaImportLayer
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.app.settings.SettingsGap
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.app.settings.SettingsRow
import com.island.phone.app.settings.SettingsSwitchRow
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.character.CharacterDraft
import com.island.phone.data.character.SaveResult
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.files.AvatarFiles
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosLongTextDialog
import kotlinx.coroutines.launch
import java.io.File

private const val PERSONA_MAX = 20000

// 头像文件的去留：选了新图但没保存就离开，要把新图删掉
private class AvatarHolder {
    var picked: String? = null
    var saved = false
}

// 角色编辑页（新建和编辑共用）：id 为 0 是新建，newIsNpc 只在新建时用来决定「NPC」开关的初始值
@Composable
fun CharacterEditScreen(
    id: Long,
    newIsNpc: Boolean,
    onBack: () -> Unit,
) {
    val colors = IslandTheme.colors
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val repo = app.characterRepository
    val scope = rememberCoroutineScope()
    val holder = remember { AvatarHolder() }

    var original by remember { mutableStateOf(CharacterDraft(name = "", isNpc = newIsNpc)) }
    var draft by remember { mutableStateOf(CharacterDraft(name = "", isNpc = newIsNpc)) }
    var loaded by remember { mutableStateOf(id == 0L) }
    var nameTouched by remember { mutableStateOf(false) }
    var nameTaken by remember { mutableStateOf(false) }
    var editingPersona by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var importTick by remember { mutableIntStateOf(0) }
    var roles by remember { mutableStateOf<List<CharacterEntity>>(emptyList()) }
    var ownerPicking by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { roles = repo.roles() }
    LaunchedEffect(id) {
        if (id != 0L) {
            val found = repo.get(id)
            if (found == null) {
                onBack()
            } else {
                val loadedDraft = CharacterDraft(
                    name = found.name,
                    avatarPath = found.avatarPath,
                    persona = found.persona,
                    isNpc = found.isNpc,
                    ownerId = found.ownerId,
                )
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

    val title = when {
        id != 0L -> stringResource(R.string.chat_title_edit_character)
        newIsNpc -> stringResource(R.string.chat_title_new_npc)
        else -> stringResource(R.string.chat_title_new_character)
    }

    Box(Modifier.fillMaxSize()) {
        ChatPage(
            title = title,
            largeTitle = false,
            backText = stringResource(R.string.chat_back),
            onBack = requestBack,
            trailing = {
                ChatNavText(
                    text = stringResource(R.string.chat_save),
                    enabled = canSave,
                    bold = true,
                    onClick = {
                        saving = true
                        scope.launch {
                            val result = if (id == 0L) repo.create(draft) else repo.update(id, draft)
                            saving = false
                            when (result) {
                                is SaveResult.Saved -> {
                                    holder.saved = true
                                    ChatRevision.bumpCharacters()
                                    onBack()
                                }
                                SaveResult.NameTaken -> nameTaken = true
                                SaveResult.NameEmpty -> nameTouched = true
                                SaveResult.NotFound -> onBack()
                            }
                        }
                    },
                )
            },
        ) {
            Spacer(Modifier.height(16.dp))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                AvatarCircle(
                    source = draft.avatarPath.orEmpty(),
                    name = draft.name,
                    size = 88.dp,
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { picker.launch("image/*") },
                )
                Spacer(Modifier.height(10.dp))
                BasicText(
                    text = stringResource(R.string.chat_pick_avatar),
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { picker.launch("image/*") },
                    style = TextStyle(color = colors.accent, fontSize = 15.sp),
                )
            }
            Spacer(Modifier.height(24.dp))

            SettingsGroup {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(if (nameInvalid) colors.red.copy(alpha = 0.12f) else Color.Transparent)
                        .heightIn(min = 44.dp)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (draft.name.isEmpty()) {
                        BasicText(
                            text = stringResource(R.string.chat_name),
                            style = TextStyle(color = colors.tertiaryLabel, fontSize = 17.sp),
                        )
                    }
                    BasicTextField(
                        value = draft.name,
                        onValueChange = {
                            nameTouched = true
                            draft = draft.copy(name = it.take(40))
                        },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = if (nameInvalid) colors.red else colors.label,
                            fontSize = 17.sp,
                        ),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            SettingsGap()

            SettingsGroup {
                SettingsRow(
                    title = stringResource(R.string.chat_row_persona),
                    value = preview(draft.persona),
                    onClick = { editingPersona = true },
                )
                SettingsRow(
                    title = stringResource(R.string.chat_row_import),
                    divider = false,
                    onClick = { importTick += 1 },
                )
            }
            SettingsGap()

            SettingsGroup {
                SettingsSwitchRow(
                    title = stringResource(R.string.chat_is_npc),
                    checked = draft.isNpc,
                    divider = draft.isNpc,
                    onChange = { draft = draft.copy(isNpc = it, ownerId = if (it) draft.ownerId else null) },
                )
                if (draft.isNpc) {
                    val ownerName = roles.firstOrNull { it.id == draft.ownerId }?.name
                        ?: stringResource(R.string.chat_owner_none)
                    SettingsRow(
                        title = stringResource(R.string.chat_row_owner),
                        value = ownerName,
                        divider = false,
                        onClick = { ownerPicking = true },
                    )
                }
            }
        }

        IosLongTextDialog(
            visible = editingPersona,
            title = stringResource(R.string.chat_row_persona),
            text = draft.persona,
            maxLength = PERSONA_MAX,
            saveText = stringResource(R.string.chat_done),
            cancelText = stringResource(R.string.chat_cancel),
            resetText = null,
            onSave = { value ->
                draft = draft.copy(persona = value)
                editingPersona = false
            },
            onReset = {},
            onDismiss = { editingPersona = false },
        )

        val ownerChoices = buildList {
            add(
                ChoiceItem(stringResource(R.string.chat_owner_none), selected = draft.ownerId == null) {
                    draft = draft.copy(ownerId = null)
                    ownerPicking = false
                },
            )
            roles.filter { it.id != id }.forEach { role ->
                add(
                    ChoiceItem(role.name, selected = draft.ownerId == role.id) {
                        draft = draft.copy(ownerId = role.id)
                        ownerPicking = false
                    },
                )
            }
        }
        IosChoiceDialog(
            visible = ownerPicking,
            title = stringResource(R.string.chat_row_owner),
            items = ownerChoices,
            cancelText = stringResource(R.string.chat_cancel),
            onDismiss = { ownerPicking = false },
        )

        PersonaImportLayer(
            trigger = importTick,
            current = draft.persona,
            maxLength = PERSONA_MAX,
        ) { draft = draft.copy(persona = it) }

        IosConfirmDialog(
            visible = confirmDiscard,
            title = stringResource(R.string.chat_discard_title),
            cancelText = stringResource(R.string.chat_keep_editing),
            confirmText = stringResource(R.string.chat_discard),
            destructive = true,
            onConfirm = {
                confirmDiscard = false
                onBack()
            },
            onDismiss = { confirmDiscard = false },
        )
    }
}

// 行右边显示内容的第一行
private fun preview(text: String): String =
    text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim().take(14)
