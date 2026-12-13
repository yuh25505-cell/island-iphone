package com.island.phone.app.chat.messages

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.app.chat.ChatEmptyState
import com.island.phone.app.chat.ChatPage
import com.island.phone.app.chat.ChatPlainList
import com.island.phone.app.chat.ChatPlusButton
import com.island.phone.app.chat.ChatRevision
import com.island.phone.data.repo.ConversationRepository
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosToast

// 「消息」标签（参照苹果「信息」）：大标题「消息」，右上角「＋」发起私聊。
// 置顶的会话在最上面一排圆形头像宫格里，其余的是通栏列表，左滑出「置顶」「删除」。
// 没有返回键（这是底部标签页）。点一行进对话页（对话页在 P9-1b 做）
@Composable
fun MessagesScreen(
    onNewCharacter: () -> Unit,
    onOpenConversation: (Long) -> Unit,
) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember { MessagesState(app.conversationRepository, scope) }
    val conversationRev = ChatRevision.conversations.intValue
    val characterRev = ChatRevision.characters.intValue

    LaunchedEffect(conversationRev, characterRev) { state.reload() }

    val yesterday = stringResource(R.string.chat_messages_yesterday)
    val unknown = stringResource(R.string.chat_messages_unknown)
    val pinText = stringResource(R.string.chat_messages_pin)
    val unpinText = stringResource(R.string.chat_messages_unpin)
    val deleteText = stringResource(R.string.chat_delete)
    val cancelText = stringResource(R.string.chat_cancel)
    val allHaveText = stringResource(R.string.chat_messages_no_role_left)
    val pinFullText = stringResource(R.string.chat_messages_pin_full, ConversationRepository.PIN_LIMIT)

    Box(Modifier.fillMaxSize()) {
        ChatPage(
            title = stringResource(R.string.chat_tab_messages),
            largeTitle = true,
            bottomInset = false,
            trailing = { ChatPlusButton { state.startChat(onNewCharacter, allHaveText) } },
        ) {
            if (!state.loaded) {
                Spacer(Modifier.height(1.dp))
            } else if (state.pinned.isEmpty() && state.others.isEmpty()) {
                ChatEmptyState(
                    buttonText = stringResource(R.string.chat_messages_start),
                    onClick = { state.startChat(onNewCharacter, allHaveText) },
                )
            } else {
                if (state.pinned.isNotEmpty()) {
                    PinnedGrid(
                        items = state.pinned,
                        unknownName = unknown,
                        onOpen = { onOpenConversation(it.conversation.id) },
                        onLongPress = { state.openPinnedAction(it, it.name ?: unknown) },
                    )
                }
                if (state.others.isNotEmpty()) {
                    ChatPlainList {
                        state.others.forEachIndexed { index, row ->
                            // 按会话编号认行：置顶、删除后下面的行不会接着用上面那行的滑动位置
                            key(row.conversation.id) {
                                val name = row.name ?: unknown
                                val time = remember(row.conversation.lastActiveAt, yesterday) {
                                    formatConversationTime(row.conversation.lastActiveAt, yesterday)
                                }
                                ConversationSwipeRow(
                                    pinText = pinText,
                                    deleteText = deleteText,
                                    onPin = { state.togglePin(row, pinFullText) },
                                    onDelete = { state.askDelete(row, name) },
                                    onClick = { onOpenConversation(row.conversation.id) },
                                ) {
                                    ConversationRowContent(row, name, time, divider = index < state.others.lastIndex)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 发起私聊：居中选角色（已有会话的角色不重复出现）
        IosChoiceDialog(
            visible = state.pickVisible,
            title = stringResource(R.string.chat_messages_pick_title),
            items = state.pickRoles.map { role -> ChoiceItem(title = role.name, onClick = { state.pick(role) }) },
            cancelText = cancelText,
            onDismiss = { state.closePick() },
        )

        // 删除会话：只删会话，或者同时删这段聊天生成的记忆
        IosChoiceDialog(
            visible = state.pendingDelete != null,
            title = stringResource(R.string.chat_messages_delete_title, state.deleteName),
            items = listOf(
                ChoiceItem(
                    title = stringResource(R.string.chat_messages_delete_only),
                    onClick = { state.confirmDelete(alsoMemory = false) },
                ),
                ChoiceItem(
                    title = stringResource(R.string.chat_messages_delete_with_memory),
                    onClick = { state.confirmDelete(alsoMemory = true) },
                ),
            ),
            cancelText = cancelText,
            onDismiss = { state.cancelDelete() },
        )

        // 置顶宫格里长按一个头像：取消置顶、删除
        IosChoiceDialog(
            visible = state.pinnedAction != null,
            title = state.actionName,
            items = listOf(
                ChoiceItem(
                    title = unpinText,
                    onClick = {
                        val target = state.pinnedAction
                        state.closePinnedAction()
                        if (target != null) state.togglePin(target, pinFullText)
                    },
                ),
                ChoiceItem(
                    title = deleteText,
                    onClick = {
                        val target = state.pinnedAction
                        val targetName = state.actionName
                        state.closePinnedAction()
                        if (target != null) state.askDelete(target, targetName)
                    },
                ),
            ),
            cancelText = cancelText,
            onDismiss = { state.closePinnedAction() },
        )

        IosToast(visible = state.toastVisible, text = state.toast, onDismiss = { state.dismissToast() })
    }
}
