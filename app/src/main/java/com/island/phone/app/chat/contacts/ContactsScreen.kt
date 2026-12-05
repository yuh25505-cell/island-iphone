package com.island.phone.app.chat.contacts

import androidx.compose.foundation.background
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.app.chat.ChatEmptyState
import com.island.phone.app.chat.ChatPage
import com.island.phone.app.chat.ChatPlusButton
import com.island.phone.app.chat.ChatSearchField
import com.island.phone.app.chat.ChatSectionHeader
import com.island.phone.app.chat.ChatRevision
import com.island.phone.app.chat.SwipeDeleteRow
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.app.settings.SettingsActionRow
import com.island.phone.app.settings.SettingsGap
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog

@Composable
fun ContactsScreen(
    onNewCharacter: (isNpc: Boolean) -> Unit,
    onOpenContact: (Long) -> Unit,
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember { ContactsState(app.characterRepository, scope) }
    val revision = ChatRevision.characters.intValue
    var menuVisible by remember { mutableStateOf(false) }

    LaunchedEffect(revision) { state.reload() }

    Box(Modifier.fillMaxSize()) {
        ChatPage(
            title = stringResource(R.string.chat_tab_contacts),
            largeTitle = true,
            bottomInset = false,
            trailing = { ChatPlusButton { menuVisible = true } },
        ) {
            val empty = state.loaded && state.roleTotal + state.npcTotal == 0 && state.keyword.isBlank()
            // 数据还没读完的那一瞬间什么都不画，免得没有联系人时搜索框先闪一下再消失
            if (!state.loaded) {
                Spacer(Modifier.height(1.dp))
            } else if (empty) {
                ChatEmptyState(
                    buttonText = stringResource(R.string.chat_new_character),
                    onClick = { onNewCharacter(false) },
                )
            } else {
                ChatSearchField(
                    value = state.keyword,
                    placeholder = stringResource(R.string.chat_search),
                    onChange = { state.updateKeyword(it) },
                )
                Spacer(Modifier.height(20.dp))
                if (state.keyword.isNotBlank()) {
                    if (state.results.isNotEmpty()) {
                        ContactGroup(state.results, state, onOpenContact)
                    }
                } else {
                    if (state.roles.isNotEmpty()) {
                        ChatSectionHeader(stringResource(R.string.chat_section_character))
                        ContactGroup(state.roles, state, onOpenContact) {
                            if (state.roles.size < state.roleTotal) {
                                SettingsActionRow(
                                    title = stringResource(R.string.chat_load_more),
                                    onClick = { state.loadMore(false) },
                                )
                            }
                        }
                        SettingsGap()
                    }
                    if (state.npcs.isNotEmpty()) {
                        ChatSectionHeader(stringResource(R.string.chat_section_npc))
                        ContactGroup(state.npcs, state, onOpenContact) {
                            if (state.npcs.size < state.npcTotal) {
                                SettingsActionRow(
                                    title = stringResource(R.string.chat_load_more),
                                    onClick = { state.loadMore(true) },
                                )
                            }
                        }
                    }
                }
            }
        }

        IosChoiceDialog(
            visible = menuVisible,
            title = stringResource(R.string.chat_new),
            items = listOf(
                ChoiceItem(stringResource(R.string.chat_new_character)) {
                    menuVisible = false
                    onNewCharacter(false)
                },
                ChoiceItem(stringResource(R.string.chat_new_npc)) {
                    menuVisible = false
                    onNewCharacter(true)
                },
            ),
            cancelText = stringResource(R.string.chat_cancel),
            onDismiss = { menuVisible = false },
        )

        val descriptions = remember(state.pendingDelete) { app.characterRepository.deletePreview() }
        IosConfirmDialog(
            visible = state.pendingDelete != null,
            title = stringResource(R.string.chat_delete_title, state.deleteName),
            message = if (descriptions.isEmpty()) {
                ""
            } else {
                stringResource(R.string.chat_delete_prefix) + descriptions.joinToString("\uff1b")
            },
            cancelText = stringResource(R.string.chat_cancel),
            confirmText = stringResource(R.string.chat_delete),
            destructive = true,
            onConfirm = { state.confirmDelete() },
            onDismiss = { state.cancelDelete() },
        )
    }
}

@Composable
private fun ContactGroup(
    items: List<CharacterEntity>,
    state: ContactsState,
    onOpen: (Long) -> Unit,
    footer: @Composable () -> Unit = {},
) {
    SettingsGroup {
        items.forEachIndexed { index, item ->
            SwipeDeleteRow(
                deleteText = stringResource(R.string.chat_delete),
                onDelete = { state.askDelete(item) },
                onClick = { onOpen(item.id) },
            ) {
                ContactRow(item, divider = index < items.lastIndex)
            }
        }
        footer()
    }
}

@Composable
private fun ContactRow(item: CharacterEntity, divider: Boolean) {
    val colors = IslandTheme.colors
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AvatarCircle(source = item.avatarPath.orEmpty(), name = item.name, size = 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(
                    text = item.name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.label, fontSize = 17.sp),
                )
                val line = item.relationship.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
                if (line.isNotEmpty()) {
                    BasicText(
                        text = line,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = colors.secondaryLabel, fontSize = 14.sp),
                    )
                }
            }
        }
        if (divider) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 72.dp)
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(colors.separator),
            )
        }
    }
}
