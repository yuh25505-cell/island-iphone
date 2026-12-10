package com.island.phone.app.chat.conversation

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.app.chat.conversation.input.FunctionItem
import com.island.phone.app.chat.conversation.input.InputBar
import com.island.phone.app.chat.conversation.input.InputGlyph
import com.island.phone.app.chat.conversation.input.InputPanel
import com.island.phone.app.chat.conversation.input.InputPanelHost
import com.island.phone.app.chat.conversation.input.LongTextEditor
import com.island.phone.app.chat.conversation.input.rememberInputPanelState
import com.island.phone.app.settings.AvatarCircle
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.MessageEntity
import com.island.phone.data.db.MessageKind
import com.island.phone.data.db.SenderType
import com.island.phone.data.repo.ChatMessageRepository
import com.island.phone.ui.control.IosNavBackArrow
import com.island.phone.ui.control.IosNavEdge
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import kotlinx.coroutines.launch

// 对话页（P9-1b，照苹果「信息」）：顶部左边返回，中间小头像加名字，右边「⋯」；
// 中间消息列表倒着排（最新在最底下），往上翻自动接着读更旧的；底部输入栏加「＋」面板、表情面板。
// 回车只是把文字存进去；「回复」按钮才让对方生成回复（P9-1c）
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ConversationScreen(id: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember(id) { ConversationState(app.chatMessageRepository, scope, id) }
    val engine = app.chatReplyEngine
    val running by engine.running.collectAsState()
    val failures by engine.failures.collectAsState()
    val notices by engine.notices.collectAsState()
    val revision by engine.revision.collectAsState()
    val replying = id in running
    val listState = rememberLazyListState()
    val colors = IslandTheme.colors
    val clipboard = LocalClipboardManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val panelState = rememberInputPanelState()
    val focusRequester = remember { FocusRequester() }
    val unknown = stringResource(R.string.chat_messages_unknown)
    val cancelText = stringResource(R.string.chat_cancel)
    val deleteText = stringResource(R.string.chat_delete)
    val copyText = stringResource(R.string.chat_conv_copy)
    val quoteText = stringResource(R.string.chat_conv_quote)
    val quoteMe = stringResource(R.string.chat_conv_quote_me)
    val quoteGone = stringResource(R.string.chat_conv_quote_gone)
    val pictureText = stringResource(R.string.chat_conv_picture)
    val searchText = stringResource(R.string.chat_conv_search)
    val recallText = stringResource(R.string.chat_conv_recall)
    val recalledMe = stringResource(R.string.chat_conv_recalled_me)
    val name = state.header?.name ?: unknown
    val avatarPath = state.header?.avatarPath.orEmpty()
    val screenWidth = LocalConfiguration.current.screenWidthDp
    val maxBubble = (screenWidth * 0.72f).dp
    val maxImage = (screenWidth * 0.6f).dp
    var editorVisible by remember { mutableStateOf(false) }
    var searchVisible by remember { mutableStateOf(false) }
    var noticeText by remember { mutableStateOf("") }

    LaunchedEffect(id) { state.start() }
    DisposableEffect(id) {
        engine.visibleId = id
        onDispose { if (engine.visibleId == id) engine.visibleId = 0L }
    }
    LaunchedEffect(revision, state.loaded) { if (state.loaded) state.refresh() }
    LaunchedEffect(notices[id]) { notices[id]?.let { noticeText = it } }

    // 本来就在最底下时，来了新消息跟着滚下去
    val newestId = state.items.firstOrNull()?.id
    LaunchedEffect(newestId) {
        if (listState.firstVisibleItemIndex <= 1) listState.animateScrollToItem(0)
    }

    fun scrollToBottom() {
        scope.launch { listState.animateScrollToItem(0) }
    }

    // 我又发了新消息：旧的「重试」清掉
    fun afterSend() {
        engine.clearFailure(id)
        scrollToBottom()
    }

    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        state.sendImages(context, uris) { afterSend() }
    }
    val functionItems = remember(pictureText) {
        listOf(
            FunctionItem(pictureText, InputGlyph.Picture) {
                panelState.close()
                pickImages.launch("image/*")
            },
        )
    }

    // 面板开着时，返回键先收面板
    BackHandler(enabled = panelState.panelOpen) { panelState.close() }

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
                .statusBarsPadding(),
        ) {
            ConversationNavBar(
                name = name,
                subtitle = if (replying) stringResource(R.string.chat_conv_typing) else null,
                avatarPath = avatarPath,
                onBack = onBack,
                onMore = { state.openMenu() },
            )
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = {
                                panelState.close()
                                keyboard?.hide()
                            },
                        )
                    },
            ) {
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
                            isSystemLine(newer) || newerShowsTime
                        val runStart = showTime || older == null || older.senderType != m.senderType ||
                            isSystemLine(older)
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
                            } else if (m.kind == MessageKind.SILENT) {
                                ChatSystemLine(stringResource(R.string.chat_conv_silent, name))
                            } else {
                                val mine = m.senderType == SenderType.USER
                                val flash = state.flashId == m.id
                                ChatMessageRow(
                                    mine = mine,
                                    showAvatar = runEnd,
                                    topGap = if (runStart) 8.dp else 2.dp,
                                    avatarPath = avatarPath,
                                    name = name,
                                ) {
                                    if (m.kind == MessageKind.IMAGE && m.filePath != null) {
                                        ChatImageBubble(
                                            path = m.filePath,
                                            sizeText = m.content,
                                            width = maxImage,
                                            flash = flash,
                                            onLongPress = { state.openAction(m) },
                                        )
                                    } else {
                                        val quotedId = m.quotedId
                                        if (quotedId != 0L) {
                                            LaunchedEffect(quotedId) { state.ensureQuote(quotedId) }
                                        }
                                        val info = if (quotedId != 0L) state.quoteCache[quotedId] else null
                                        val quote = info?.let {
                                            ChatQuoteView(
                                                author = if (it.mine) quoteMe else name,
                                                text = if (it.missing) quoteGone else it.text,
                                            )
                                        }
                                        ChatTextBubble(
                                            text = bubbleText(m),
                                            mine = mine,
                                            tail = runEnd,
                                            maxWidth = maxBubble,
                                            flash = flash,
                                            quote = quote,
                                            onQuoteClick = {
                                                scope.launch {
                                                    val position = state.locate(quotedId)
                                                    if (position >= 0) {
                                                        listState.animateScrollToItem(position)
                                                        state.flash(quotedId)
                                                    }
                                                }
                                            },
                                            onLongPress = { state.openAction(m) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                ChatToBottomButton(
                    visible = !atBottom && state.items.isNotEmpty(),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 12.dp),
                    onClick = { scrollToBottom() },
                )
            }
            if (id in failures && !replying) {
                ChatRetryRow(text = stringResource(R.string.chat_conv_retry), onClick = { engine.reply(id) })
            }
            val quoting = state.quoting
            InputBar(
                value = state.input,
                onValueChange = { state.input = it },
                onSend = {
                    state.send { afterSend() }
                    if (panelState.panelOpen) panelState.close()
                },
                replyText = stringResource(if (replying) R.string.chat_conv_stop else R.string.chat_conv_reply),
                replyEnabled = state.loaded,
                onReply = { if (replying) engine.stop(id) else engine.reply(id) },
                focusRequester = focusRequester,
                plusActive = panelState.panel == InputPanel.Function,
                emojiActive = panelState.panel == InputPanel.Emoji,
                onPlus = {
                    if (panelState.panel == InputPanel.Function) {
                        panelState.toKeyboard()
                        runCatching { focusRequester.requestFocus() }
                        keyboard?.show()
                    } else {
                        panelState.open(InputPanel.Function)
                        keyboard?.hide()
                    }
                },
                onEmoji = {
                    if (panelState.panel == InputPanel.Emoji) {
                        panelState.toKeyboard()
                        runCatching { focusRequester.requestFocus() }
                        keyboard?.show()
                    } else {
                        panelState.open(InputPanel.Emoji)
                        keyboard?.hide()
                    }
                },
                onFieldTap = {
                    if (panelState.panelOpen) panelState.toKeyboard()
                    keyboard?.show()
                },
                onExpand = {
                    panelState.close()
                    editorVisible = true
                },
                quoteAuthor = quoting?.let { if (it.senderType == SenderType.USER) quoteMe else name },
                quoteText = quoting?.let { ChatMessageRepository.quoteLine(it) }.orEmpty(),
                onCancelQuote = { state.cancelQuote() },
            )
            InputPanelHost(state = panelState, functionItems = functionItems)
        }

        // 长按一条消息：复制（文字）、引用、撤回（我发的、两分钟内）、删除（只删本地）
        val target = state.actionMessage
        val actionItems = buildList {
            if (target != null) {
                if (target.kind == MessageKind.TEXT) {
                    add(
                        ChoiceItem(
                            title = copyText,
                            onClick = {
                                clipboard.setText(AnnotatedString(target.content))
                                state.closeAction()
                            },
                        ),
                    )
                }
                add(
                    ChoiceItem(
                        title = quoteText,
                        onClick = {
                            state.startQuote(target)
                            runCatching { focusRequester.requestFocus() }
                            keyboard?.show()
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
            title = target?.let { ChatMessageRepository.quoteLine(it) }.orEmpty(),
            items = actionItems,
            cancelText = cancelText,
            onDismiss = { state.closeAction() },
        )

        // 右上角「⋯」：搜索聊天记录、清空聊天
        IosChoiceDialog(
            visible = state.menuVisible,
            title = name,
            items = listOf(
                ChoiceItem(
                    title = searchText,
                    onClick = {
                        state.closeMenu()
                        panelState.close()
                        keyboard?.hide()
                        searchVisible = true
                    },
                ),
                ChoiceItem(title = stringResource(R.string.chat_conv_clear), onClick = { state.askClear() }),
            ),
            cancelText = cancelText,
            onDismiss = { state.closeMenu() },
        )
        IosConfirmDialog(
            visible = state.clearVisible,
            title = stringResource(R.string.chat_conv_clear_title, name),
            cancelText = cancelText,
            confirmText = stringResource(R.string.chat_conv_clear_confirm),
            onConfirm = {
                engine.stop(id)
                engine.clearFailure(id)
                state.confirmClear()
            },
            onDismiss = { state.cancelClear() },
            destructive = true,
        )

        // 回复前缺设置（接口、人设等）时的提示
        IosConfirmDialog(
            visible = notices[id] != null,
            title = noticeText,
            cancelText = cancelText,
            confirmText = stringResource(R.string.chat_conv_ok),
            onConfirm = { engine.dismissNotice(id) },
            onDismiss = { engine.dismissNotice(id) },
        )

        // 长文全屏编辑：盖在整个对话页上面
        LongTextEditor(
            visible = editorVisible,
            initial = state.input,
            sendText = stringResource(R.string.chat_conv_send),
            cancelText = cancelText,
            onSend = { text ->
                state.input = text
                editorVisible = false
                state.send { afterSend() }
            },
            onCancel = { text ->
                state.input = text
                editorVisible = false
            },
        )

        // 搜索聊天记录：点一条结果回到对话页，跳到那条消息并闪一下
        ConversationSearchOverlay(
            visible = searchVisible,
            conversationId = id,
            name = name,
            avatarPath = avatarPath,
            repo = app.chatMessageRepository,
            onClose = { searchVisible = false },
            onPick = { messageId ->
                searchVisible = false
                scope.launch {
                    val position = state.locate(messageId)
                    if (position >= 0) {
                        listState.scrollToItem(position)
                        state.flash(messageId)
                    }
                }
            },
        )
    }
}

// 居中一行的系统提示（撤回、已读不回），气泡的连续分组在这里断开
private fun isSystemLine(m: MessageEntity): Boolean =
    m.kind == MessageKind.RECALLED || m.kind == MessageKind.SILENT

// 专门的气泡还没做的类型，先用带方括号的文字显示
private fun bubbleText(m: MessageEntity): String = when (m.kind) {
    MessageKind.IMAGE -> "[图片] ${m.content}"
    MessageKind.STICKER -> "[表情] ${m.content}"
    MessageKind.VOICE -> "[语音] ${m.content}"
    else -> m.content
}

// 回复失败时，最后一条消息下面居中的「重试」
@Composable
private fun ChatRetryRow(text: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        BasicText(
            text = text,
            modifier = Modifier
                .alpha(if (pressed) 0.4f else 1f)
                .clickable(interactionSource = source, indication = null, onClick = onClick)
                .padding(horizontal = 24.dp, vertical = 8.dp),
            style = TextStyle(color = IslandTheme.colors.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
        )
    }
}

// 对话页自己的导航栏：左返回，中间小头像加名字（点了和「⋯」一样），右「⋯」，底下一条细线
@Composable
private fun ConversationNavBar(
    name: String,
    subtitle: String?,
    avatarPath: String,
    onBack: () -> Unit,
    onMore: () -> Unit,
) {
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
            Column {
                BasicText(
                    text = name,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 180.dp),
                    style = TextStyle(color = colors.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
                )
                if (subtitle != null) {
                    BasicText(
                        text = subtitle,
                        maxLines = 1,
                        style = TextStyle(color = colors.secondaryLabel, fontSize = 11.sp),
                    )
                }
            }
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
