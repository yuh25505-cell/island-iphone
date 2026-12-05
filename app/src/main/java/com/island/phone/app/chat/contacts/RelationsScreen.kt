package com.island.phone.app.chat.contacts

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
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
import com.island.phone.app.chat.ChatNavText
import com.island.phone.app.chat.ChatPage
import com.island.phone.app.chat.ChatRevision
import com.island.phone.app.chat.ChatSectionHeader
import com.island.phone.app.settings.SettingsGap
import com.island.phone.app.settings.SettingsGroup
import com.island.phone.app.settings.SettingsRow
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.character.RelationEdge
import com.island.phone.data.character.RelationNode
import com.island.phone.data.character.RelationTree
import com.island.phone.data.db.character.RelationKind
import com.island.phone.ui.dialog.IosLongTextDialog
import com.island.phone.ui.dialog.IosRelationEdgeDialog
import com.island.phone.ui.dialog.RelationEdgeDraft
import kotlinx.coroutines.launch

private const val LABEL_MAX = 200
private const val NOTE_MAX = 2000

private val TYPE_NAME_RES = intArrayOf(
    R.string.relweb_type_0,
    R.string.relweb_type_1,
    R.string.relweb_type_2,
    R.string.relweb_type_3,
    R.string.relweb_type_4,
    R.string.relweb_type_5,
    R.string.relweb_type_6,
)

private val EMPTY_DRAFT = RelationEdgeDraft(label = "", type = 0, dashed = false)

// 关系设定（关系网）：id 是角色的 ID。
// 最上面是整体说明；下面是一张关系网：每个人是一个头像点，每段关系是一条有方向的线，
// 角色和 NPC、NPC 和 NPC、我的人设和 NPC 之间的关系都在这张网里，双方对彼此的态度可以不一样。
// 头像可以拖动换位置，位置会记住；导航栏的「重排」把所有人放回自动摆放，「复位」只回到默认的平移和缩放。
// 关系网下面保留原来的「每个人和其他人」的列表，没连线的人也能从这里设关系。
// 点一个人再点另一个人、点一条线、点列表里的一行，都在居中弹窗里编辑这一对人的两个方向。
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
    var pair by remember { mutableStateOf<Pair<RelationNode, RelationNode>?>(null) }
    var pairOpen by remember { mutableStateOf(false) }
    var editingNote by remember { mutableStateOf(false) }
    val view = remember { RelationViewState() }
    val colors = IslandTheme.colors
    val typeColors = relationTypeColors(colors)
    val typeNames = TYPE_NAME_RES.map { stringResource(it) }
    val roleNames = listOf(
        stringResource(R.string.relweb_role_char),
        stringResource(R.string.relweb_role_npc),
        stringResource(R.string.relweb_role_me),
    )

    LaunchedEffect(id, revision, tick) {
        tree = repo.tree(id)
        loaded = true
    }
    // 角色已经不存在，或者它自己是 NPC：回到上一页
    LaunchedEffect(loaded, tree) {
        if (loaded && tree == null) onBack()
    }

    // 弹窗里这一对人的信息。关弹窗时 pair 不清空，免得淡出的时候标题变空
    val t = tree
    val first = pair?.first
    val second = pair?.second
    val firstName = if (t != null && first != null) nodeName(t, first) else ""
    val secondName = if (t != null && second != null) nodeName(t, second) else ""
    val forward = if (t != null && first != null && second != null) draftOf(t.edge(first, second)) else EMPTY_DRAFT
    val backward = if (t != null && first != null && second != null) draftOf(t.edge(second, first)) else EMPTY_DRAFT
    val arranged = view.dragged.isNotEmpty() || (t != null && t.positions.isNotEmpty())

    Box(Modifier.fillMaxSize()) {
        ChatPage(
            title = stringResource(R.string.chat_relations_title),
            largeTitle = false,
            backText = stringResource(R.string.chat_back),
            onBack = onBack,
            trailing = {
                Row {
                    if (arranged) {
                        ChatNavText(
                            text = stringResource(R.string.relweb_rearrange),
                            onClick = {
                                view.clearLayout()
                                scope.launch {
                                    repo.resetPositions(id)
                                    tick += 1
                                }
                            },
                        )
                    }
                    if (view.moved) {
                        ChatNavText(text = stringResource(R.string.relweb_reset), onClick = { view.reset() })
                    }
                }
            },
        ) {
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
                Spacer(Modifier.height(16.dp))
                RelationWeb(
                    tree = t,
                    state = view,
                    onPair = { x, y ->
                        pair = x to y
                        pairOpen = true
                    },
                    onMoved = { node, x, y ->
                        scope.launch { repo.savePosition(id, node, x, y) }
                    },
                )
                Spacer(Modifier.height(12.dp))
                RelationLegend(roleNames = roleNames, typeNames = typeNames)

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
                                SettingsRow(
                                    title = name,
                                    value = rowValue(context, t, ownerNode, node),
                                    divider = position < others.lastIndex,
                                    onClick = {
                                        pair = ownerNode to node
                                        pairOpen = true
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        IosRelationEdgeDialog(
            visible = pairOpen,
            title = context.getString(R.string.relweb_pair_title, firstName, secondName),
            forwardTitle = context.getString(R.string.relweb_direction, firstName, secondName),
            backwardTitle = context.getString(R.string.relweb_direction, secondName, firstName),
            forward = forward,
            backward = backward,
            typeNames = typeNames,
            typeColors = typeColors,
            dashedText = stringResource(R.string.relweb_dashed),
            saveText = stringResource(R.string.chat_done),
            deleteText = stringResource(R.string.relweb_delete),
            cancelText = stringResource(R.string.chat_cancel),
            maxLength = LABEL_MAX,
            canDelete = forward != EMPTY_DRAFT || backward != EMPTY_DRAFT,
            onSave = { f, b ->
                pairOpen = false
                val x = first
                val y = second
                if (x != null && y != null) {
                    scope.launch {
                        repo.setPair(
                            x,
                            y,
                            RelationEdge(f.label, f.type, f.dashed),
                            RelationEdge(b.label, b.type, b.dashed),
                        )
                        tick += 1
                    }
                }
            },
            onDelete = {
                pairOpen = false
                val x = first
                val y = second
                if (x != null && y != null) {
                    scope.launch {
                        repo.setPair(x, y, RelationEdge("", 0, false), RelationEdge("", 0, false))
                        tick += 1
                    }
                }
            },
            onDismiss = { pairOpen = false },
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

private fun draftOf(edge: RelationEdge?): RelationEdgeDraft =
    if (edge == null) EMPTY_DRAFT else RelationEdgeDraft(edge.label, edge.type, edge.dashed)

private fun nodeName(tree: RelationTree, node: RelationNode): String = when {
    node.kind == RelationKind.PERSONA -> tree.personas.firstOrNull { it.id == node.id }?.name.orEmpty()
    node.id == tree.root.id -> tree.root.name
    else -> tree.npcs.firstOrNull { it.id == node.id }?.name.orEmpty()
}

// 列表里一行右边放的字：两个方向各取第一行的前十几个字，中间用斜杠隔开；都没写字就放类型名
private fun rowValue(context: Context, tree: RelationTree, x: RelationNode, y: RelationNode): String {
    val forward = tree.edge(x, y)
    val backward = tree.edge(y, x)
    val texts = listOfNotNull(forward?.label, backward?.label)
        .map { firstLine(it) }
        .filter { it.isNotEmpty() }
    if (texts.isNotEmpty()) return texts.joinToString(" / ").take(16)
    val edge = forward ?: backward ?: return ""
    return context.getString(TYPE_NAME_RES[edge.type.coerceIn(0, TYPE_NAME_RES.size - 1)])
}

// 行右边只放第一行的前十几个字
private fun firstLine(text: String): String =
    text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim().take(12)
