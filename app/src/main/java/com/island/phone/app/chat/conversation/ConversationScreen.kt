package com.island.phone.app.chat.conversation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.app.chat.conversation.input.InputBar
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.MessageKind
import com.island.phone.data.db.SenderType
import com.island.phone.ui.control.IosNavBackArrow
import com.island.phone.ui.control.IosNavEdge
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import kotlinx.coroutines.launch

// 对话页（P9-1b，照苹果「信息」）：顶部左边返回，中间小头像加名字，右边「⋯」；
// 中间消息列表倒着排（最新在最底下），往上翻自动接着读更旧的；底部输入栏。
// 这一页不调用模型：回车只是把文字存进去
@Composable
fun ConversationScreen(id: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember(id) { ConversationState(app.chatMessageRepository, scope, id) }
    val listState = rememberLazyListState()
    val colors = IslandTheme.colors
    val clipboard = LocalClipboardManager.current
    val unknown = stringResource(R.string.chat_messages_unknown)
    val cancelText = stringResource(R.string.chat_cancel)
    val deleteText = stringResource(R.string.chat_delete)
    val copyText = stringResource(R.string.chat_conv_copy)
    val recallText = stringResource(R.string.chat_conv_recall)
    val recalledMe = stringResource(R.string.chat_conv_recalled_me)
    val name = state.header?.name ?: unknown
    val avatarPath = state.header?.avatarPath.orEmpty()
    val maxBubble = (LocalConfiguration.current.screenWidthDp * 0.72f).dp

    LaunchedEffect(id) { state.start() }

    // 往上翻到离最旧的还剩 10 条时，提前取下一页
    val nearTop by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 1 - ConversationState.PREFETCH
        }
    }
    LaunchedEffect(nearTop, state.items.size) { if (nearTop) state.loadMore() }

    // 在最底下时清零未读
    val atBottom by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }
    LaunchedEffect(atBottom, state.loaded, state.items.size) {
        if (atBottom && state.loaded) state.markRead()
    }

    Box(Modifier.fillMaxSize().background(colors.background)) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            ConversationNavBar(
                name = name,
                avatarPath = avatarPath,
                onBack = onBack,
                onMore = { state.openMenu() },
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 10.dp),
                ) {
                    itemsIndexed(
                        items = state.items,
                        key = { _, m -> m.id },
                        contentType = { _, m -> m.kind * 10 + m.senderType },
                    ) { index, m ->
                        val newer = state.items.getOrNull(index - 1)
                        val older = state.items.getOrNull(index + 1)
                        val gap = ConversationState.TIME_GAP_MS
                        val showTime = if (older == null) !state.hasMore else m.createdAt - older.createdAt >= gap
                        val newerShowsTime = newer != null && newer.createdAt - m.createdAt >= gap
                        val runEnd = newer == null || newer.senderType != m.senderType ||
                            newer.kind == MessageKind.RECALLED || newerShowsTime
                        val runStart = showTime || older == null || older.senderType != m.senderType ||
                            older.kind == MessageKind.RECALLED
                        Column(Modifier.fillMaxWidth()) {
                            if (showTime) ChatTimeSeparator(m.createdAt)
                            if (m.kind == MessageKind.RECALLED) {
                                ChatSystemLine(
                                    if (m.senderType == SenderType.USER) {
                                        recalledMe
                                    } else {
                                        stringResource(R.string.chat_conv_recalled_other, name)
                                    },
                                )
                            } else {
                                ChatMessageRow(
                                    text = m.content,
                                    mine = m.senderType == SenderType.USER,
                                    tail = runEnd,
                                    showAvatar = runEnd,
                                    topGap = if (runStart) 8.dp else 2.dp,
                                    avatarPath = avatarPath,
                                    name = name,
                                    maxWidth = maxBubble,
                                    onLongPress = { state.openAction(m) },
                                )
                            }
                        }
                    }
                }
                ChatToBottomButton(
                    visible = !atBottom && state.items.isNotEmpty(),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 12.dp),
                    onClick = { scope.launch { listState.animateScrollToItem(0) } },
                )
            }
            InputBar(
                value = state.input,
                onValueChange = { state.input = it },
                onSend = { state.send { scope.launch { listState.animateScrollToItem(0) } } },
                replyText = stringResource(R.string.chat_conv_reply),
                replyEnabled = false,
                onReply = {},
            )
        }

        // 长按一条消息：复制、撤回（我发的、两分钟内）、删除（只删本地）
        val target = state.actionMessage
        val actionItems = buildList {
            if (target != null) {
                add(
                    ChoiceItem(
                        title = copyText,
                        onClick = {
                            clipboard.setText(AnnotatedString(target.content))
                            state.closeAction()
                        },
                    ),
                )
                if (state.canRecall(target)) {
                    add(ChoiceItem(title = recallText, onClick = { state.recall(target) }))
                }
                add(ChoiceItem(title = deleteText, onClick = { state.deleteMessage(target) }))
            }
        }
        IosChoiceDialog(
            visible = state.actionVisible,
            title = target?.content?.replace('\n', ' ')?.take(40).orEmpty(),
            items = actionItems,
            cancelText = cancelText,
            onDismiss = { state.closeAction() },
        )

        // 右上角「⋯」：清空聊天（搜索聊天记录在搜索那一批加）
        IosChoiceDialog(
            visible = state.menuVisible,
            title = name,
            items = listOf(ChoiceItem(title = stringResource(R.string.chat_conv_clear), onClick = { state.askClear() })),
            cancelText = cancelText,
            onDismiss = { state.closeMenu() },
        )
        IosConfirmDialog(
            visible = state.clearVisible,
            title = stringResource(R.string.chat_conv_clear_title, name),
            cancelText = cancelText,
            confirmText = stringResource(R.string.chat_conv_clear_confirm),
            onConfirm = { state.confirmClear() },
            onDismiss = { state.cancelClear() },
            destructive = true,
        )
    }
}

// 对话页自己的导航栏：左返回，中间小头像加名字（点了和「⋯」一样），右「⋯」，底下一条细线
@Composable
private fun ConversationNavBar(name: String, avatarPath: String, onBack: () -> Unit, onMore: () -> Unit) {
    val colors = IslandTheme.colors
    Box(Modifier.fillMaxWidth().height(52.dp).background(colors.background)) {
        IosNavBackArrow(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart))
        Row(
            Modifier
                .align(Alignment.Center)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onMore),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AvatarCircle(source = avatarPath, name = name, size = 30.dp)
            Spacer(Modifier.width(8.dp))
            BasicText(
                text = name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 180.dp),
                style = TextStyle(color = colors.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
            )
        }
        ConversationMoreButton(modifier = Modifier.align(Alignment.CenterEnd), onClick = onMore)
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(0.5.dp)
                .background(colors.separator),
        )
    }
}

// 右上角「⋯」：三个圆点，右边缘离屏幕右边 IosNavEdge
@Composable
private fun ConversationMoreButton(modifier: Modifier, onClick: () -> Unit) {
    val tint = IslandTheme.colors.accent
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier
            .padding(end = IosNavEdge - 16.dp)
            .size(width = 52.dp, height = 44.dp)
            .alpha(if (pressed) 0.4f else 1f)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(width = 22.dp, height = 6.dp)) {
            val r = size.height / 2f
            val step = (size.width - r * 2f) / 2f
            for (i in 0..2) drawCircle(tint, radius = r, center = Offset(r + step * i, r))
        }
    }
}
