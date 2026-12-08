package com.island.phone.app.chat.contacts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import com.island.phone.app.chat.ChatCard
import com.island.phone.app.chat.ChatCardRow
import com.island.phone.app.chat.ChatCardText
import com.island.phone.app.chat.ChatPage
import com.island.phone.app.chat.ChatRevision
import com.island.phone.app.chat.ChatTile
import com.island.phone.app.chat.ChatTileGlyph
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.ui.dialog.IosActionSheet
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.SheetAction
import kotlinx.coroutines.launch

// 联系人详情（参照苹果通讯录的联系人卡片）：大头像、名字、关系一行字，下面一排快捷按钮（编辑、关系、删除），
// 再下面是圆角信息卡（人设、类型、所属角色）。绑了多个角色的 NPC 点「关系」先在底部操作表里选进哪一个；删除是居中确认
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
        ) {
            val item = character
            if (item != null) {
                Spacer(Modifier.height(12.dp))
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    AvatarCircle(source = item.avatarPath.orEmpty(), name = item.name, size = 104.dp)
                    Spacer(Modifier.height(12.dp))
                    BasicText(
                        text = item.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 24.dp),
                        style = TextStyle(
                            color = colors.label,
                            fontSize = 26.sp,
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
                Spacer(Modifier.height(20.dp))

                // 角色自己进关系设定；绑了角色的 NPC：只绑了一个就直接进那个角色的，绑了多个先选进哪一个
                val showRelations = !item.isNpc || boundRoles.isNotEmpty()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ChatTile(
                        label = stringResource(R.string.chat_edit),
                        glyph = ChatTileGlyph.EDIT,
                        modifier = Modifier.weight(1f),
                        onClick = onEdit,
                    )
                    if (showRelations) {
                        ChatTile(
                            label = stringResource(R.string.chat_row_relationship),
                            glyph = ChatTileGlyph.LINK,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                when {
                                    !item.isNpc -> onOpenRelations(item.id)
                                    boundRoles.size == 1 -> onOpenRelations(boundRoles.first().id)
                                    else -> pickingRelations = true
                                }
                            },
                        )
                    }
                    ChatTile(
                        label = stringResource(R.string.chat_delete),
                        glyph = ChatTileGlyph.TRASH,
                        modifier = Modifier.weight(1f),
                        destructive = true,
                        onClick = { confirmDelete = true },
                    )
                }

                if (item.persona.isNotBlank()) {
                    Spacer(Modifier.height(16.dp))
                    ChatCard {
                        ChatCardText(stringResource(R.string.chat_row_persona), item.persona)
                    }
                }
                Spacer(Modifier.height(16.dp))
                ChatCard {
                    ChatCardRow(
                        title = stringResource(R.string.chat_row_kind),
                        value = stringResource(
                            if (item.isNpc) R.string.chat_kind_npc else R.string.chat_kind_character,
                        ),
                        divider = item.isNpc,
                    )
                    if (item.isNpc) {
                        ChatCardRow(
                            title = stringResource(R.string.chat_row_owner),
                            value = boundRoles.joinToString("、") { it.name }
                                .ifEmpty { stringResource(R.string.chat_owner_none) },
                            divider = false,
                        )
                    }
                }
            }
        }

        IosActionSheet(
            visible = pickingRelations,
            actions = boundRoles.map { role ->
                SheetAction(role.name) {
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
