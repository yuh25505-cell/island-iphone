package com.island.phone.app.chat.contacts

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.island.phone.app.chat.ChatPage
import com.island.phone.app.chat.ChatRevision
import com.island.phone.app.chat.ChatSectionHeader
import com.island.phone.app.settings.SettingsGap
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.app.settings.SettingsRow
import com.island.phone.data.character.RelationNode
import com.island.phone.data.character.RelationTree
import com.island.phone.ui.dialog.IosLongTextDialog
import kotlinx.coroutines.launch

private const val LABEL_MAX = 200
private const val NOTE_MAX = 2000

// 关系设定（关系树）：id 是角色的 ID。
// 顶上一行是整体说明；下面每个角色或 NPC 一段，段里列出它和「排在后面的角色或 NPC」以及「我的每一个人设」之间的关系。
// 角色和 NPC 的每一对、角色或 NPC 和每个人设的每一对，都只出现一次，点一下在居中弹窗里填，留空就是清掉。
@Composable
fun RelationsScreen(
    id: Long,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val repo = app.relationRepository
    val scope = rememberCoroutineScope()
    val revision = ChatRevision.characters.intValue
    var tree by remember { mutableStateOf<RelationTree?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Pair<RelationNode, RelationNode>?>(null) }
    var editTitle by remember { mutableStateOf("") }
    var editText by remember { mutableStateOf("") }
    var editingNote by remember { mutableStateOf(false) }

    LaunchedEffect(id, revision, tick) {
        tree = repo.tree(id)
        loaded = true
    }
    // 角色已经不存在，或者它自己是 NPC：回到上一页
    LaunchedEffect(loaded, tree) {
        if (loaded && tree == null) onBack()
    }

    Box(Modifier.fillMaxSize()) {
        ChatPage(
            title = stringResource(R.string.chat_relations_title),
            largeTitle = false,
            backText = stringResource(R.string.chat_back),
            onBack = onBack,
        ) {
            val t = tree
            if (t != null) {
                Spacer(Modifier.height(12.dp))
                SettingsGroup {
                    SettingsRow(
                        title = stringResource(R.string.chat_relations_note),
                        value = firstLine(t.root.relationship),
                        divider = false,
                        onClick = { editingNote = true },
                    )
                }
                val characters = listOf(t.root) + t.npcs
                characters.forEachIndexed { index, owner ->
                    val ownerNode = RelationNode.character(owner.id)
                    val others = characters.drop(index + 1).map { RelationNode.character(it.id) to it.name } +
                        t.personas.map { RelationNode.persona(it.id) to it.name }
                    if (others.isNotEmpty()) {
                        SettingsGap()
                        ChatSectionHeader(owner.name)
                        SettingsGroup {
                            others.forEachIndexed { position, (node, name) ->
                                val label = t.label(ownerNode, node)
                                SettingsRow(
                                    title = name,
                                    value = firstLine(label),
                                    divider = position < others.lastIndex,
                                    onClick = {
                                        editing = ownerNode to node
                                        editText = label
                                        editTitle = context.getString(R.string.chat_relation_pair, owner.name, name)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        IosLongTextDialog(
            visible = editing != null,
            title = editTitle,
            text = editText,
            maxLength = LABEL_MAX,
            saveText = stringResource(R.string.chat_done),
            cancelText = stringResource(R.string.chat_cancel),
            resetText = null,
            onSave = { value ->
                val pair = editing
                editing = null
                if (pair != null) {
                    scope.launch {
                        repo.setLabel(pair.first, pair.second, value)
                        tick += 1
                    }
                }
            },
            onReset = {},
            onDismiss = { editing = null },
        )

        IosLongTextDialog(
            visible = editingNote,
            title = stringResource(R.string.chat_relations_note),
            text = tree?.root?.relationship.orEmpty(),
            maxLength = NOTE_MAX,
            saveText = stringResource(R.string.chat_done),
            cancelText = stringResource(R.string.chat_cancel),
            resetText = null,
            onSave = { value ->
                editingNote = false
                scope.launch {
                    repo.setNote(id, value)
                    ChatRevision.bumpCharacters()
                }
            },
            onReset = {},
            onDismiss = { editingNote = false },
        )
    }
}

// 行右边只放第一行的前十几个字
private fun firstLine(text: String): String =
    text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim().take(12)
