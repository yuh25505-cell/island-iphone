package com.island.phone.app.chat.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.app.chat.ChatNavText
import com.island.phone.app.chat.ChatPage
import com.island.phone.app.chat.ChatRevision
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.app.settings.SettingsActionRow
import com.island.phone.app.settings.SettingsGap
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.app.settings.SettingsRow
import com.island.phone.app.settings.SettingsValueRow
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import kotlinx.coroutines.launch

@Composable
fun ContactDetailScreen(
    id: Long,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onOpenRelations: (Long) -> Unit,
) {
    val colors = IslandTheme.colors
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val repo = app.characterRepository
    val scope = rememberCoroutineScope()
    val revision = ChatRevision.characters.intValue
    var character by remember { mutableStateOf<CharacterEntity?>(null) }
    // NPC 绑定的角色（可能有多个）
    var boundRoles by remember { mutableStateOf<List<CharacterEntity>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pickingRelations by remember { mutableStateOf(false) }
    var lastName by remember { mutableStateOf("") }

    LaunchedEffect(id, revision) {
        val found = repo.get(id)
        character = found
        boundRoles = if (found != null && found.isNpc) repo.boundRoles(id) else emptyList()
        if (found != null) lastName = found.name
        loaded = true
    }
    // 角色已经不存在（比如刚删掉），直接回到上一页
    LaunchedEffect(loaded, character) {
        if (loaded && character == null) onBack()
    }

    Box(Modifier.fillMaxSize()) {
        ChatPage(
            title = character?.name.orEmpty(),
            largeTitle = false,
            backText = stringResource(R.string.chat_tab_contacts),
            onBack = onBack,
            trailing = {
                if (character != null) ChatNavText(text = stringResource(R.string.chat_edit), onClick = onEdit)
            },
        ) {
            val item = character
            if (item != null) {
                Spacer(Modifier.height(12.dp))
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    AvatarCircle(source = item.avatarPath.orEmpty(), name = item.name, size = 96.dp)
                    Spacer(Modifier.height(12.dp))
                    BasicText(
                        text = item.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 24.dp),
                        style = TextStyle(
                            color = colors.label,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        ),
                    )
                    if (item.relationship.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        BasicText(
                            text = item.relationship.lineSequence().first { it.isNotBlank() },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 32.dp),
                            style = TextStyle(
                                color = colors.secondaryLabel,
                                fontSize = 15.sp,
                                textAlign = TextAlign.Center,
                            ),
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
                SettingsGroup {
                    if (item.persona.isNotBlank()) {
                        FoldedTextRow(stringResource(R.string.chat_row_persona), item.persona)
                    }
                    SettingsValueRow(
                        title = stringResource(R.string.chat_row_kind),
                        value = stringResource(
                            if (item.isNpc) R.string.chat_kind_npc else R.string.chat_kind_character,
                        ),
                        divider = item.isNpc,
                    )
                    if (item.isNpc) {
                        SettingsValueRow(
                            title = stringResource(R.string.chat_row_owner),
                            value = boundRoles.joinToString("、") { it.name }
                                .ifEmpty { stringResource(R.string.chat_owner_none) },
                            divider = false,
                        )
                    }
                }
                // 角色自己进关系设定；绑定了角色的 NPC：只绑了一个就直接进那个角色的，绑了多个先选进哪一个
                val showRelations = !item.isNpc || boundRoles.isNotEmpty()
                if (showRelations) {
                    SettingsGap()
                    SettingsGroup {
                        SettingsRow(
                            title = stringResource(R.string.chat_row_relationship),
                            divider = false,
                            onClick = {
                                when {
                                    !item.isNpc -> onOpenRelations(item.id)
                                    boundRoles.size == 1 -> onOpenRelations(boundRoles.first().id)
                                    else -> pickingRelations = true
                                }
                            },
                        )
                    }
                }
                SettingsGap()
                SettingsGroup {
                    SettingsActionRow(
                        title = stringResource(R.string.chat_delete_character),
                        color = colors.red,
                        onClick = { confirmDelete = true },
                    )
                }
            }
        }

        IosChoiceDialog(
            visible = pickingRelations,
            title = stringResource(R.string.chat_row_relationship),
            items = boundRoles.map { role ->
                ChoiceItem(role.name) {
                    pickingRelations = false
                    onOpenRelations(role.id)
                }
            },
            cancelText = stringResource(R.string.chat_cancel),
            onDismiss = { pickingRelations = false },
        )

        val descriptions = remember(confirmDelete) { repo.deletePreview() }
        IosConfirmDialog(
            visible = confirmDelete,
            title = stringResource(R.string.chat_delete_title, lastName),
            message = if (descriptions.isEmpty()) {
                ""
            } else {
                stringResource(R.string.chat_delete_prefix) + descriptions.joinToString("\uff1b")
            },
            cancelText = stringResource(R.string.chat_cancel),
            confirmText = stringResource(R.string.chat_delete),
            destructive = true,
            onConfirm = {
                confirmDelete = false
                scope.launch {
                    runCatching { repo.delete(id) }
                    ChatRevision.bumpCharacters()
                }
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

// 一段长文字：默认只显示几行，点一下展开看全文
@Composable
private fun FoldedTextRow(title: String, text: String) {
    val colors = IslandTheme.colors
    var expanded by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                expanded = !expanded
            },
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            BasicText(text = title, style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp))
            Spacer(Modifier.height(4.dp))
            BasicText(
                text = text,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.label, fontSize = 16.sp, lineHeight = 22.sp),
            )
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp)
                .fillMaxWidth()
                .height(0.5.dp)
                .background(colors.separator),
        )
    }
}
