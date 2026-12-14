package com.island.phone.app.chat.conversation

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.island.phone.IslandApplication
import com.island.phone.R
import com.island.phone.ai.voice.VoiceTranscriber
import com.island.phone.app.chat.ChatRevision
import com.island.phone.app.chat.conversation.input.EmojiPanel
import com.island.phone.app.chat.conversation.input.FunctionItem
import com.island.phone.app.chat.conversation.input.InputBar
import com.island.phone.app.chat.conversation.input.InputGlyph
import com.island.phone.app.chat.conversation.input.InputPanel
import com.island.phone.app.chat.conversation.input.InputPanelHost
import com.island.phone.app.chat.conversation.input.LongTextEditor
import com.island.phone.app.chat.conversation.input.rememberInputPanelState
import com.island.phone.app.chat.conversation.reply.AutoReplyRule
import com.island.phone.core.theme.IslandTheme
import com.island.phone.data.db.MessageEntity
import com.island.phone.data.db.MessageKind
import com.island.phone.data.db.SenderType
import com.island.phone.data.db.chat.ChatSettingsEntity
import com.island.phone.data.files.mediaDir
import com.island.phone.data.repo.ChatMessageRepository
import com.island.phone.data.repo.ChatTransferRepository
import com.island.phone.data.repo.LocationContent
import com.island.phone.data.repo.MusicContent
import com.island.phone.data.repo.TransferContent
import com.island.phone.ui.dialog.ChoiceItem
import com.island.phone.ui.dialog.FormField
import com.island.phone.ui.dialog.IosChoiceDialog
import com.island.phone.ui.dialog.IosConfirmDialog
import com.island.phone.ui.dialog.IosFormDialog
import com.island.phone.ui.glass.LocalGlassBackdrop
import com.island.phone.ui.glass.glassSource
import com.island.phone.ui.glass.rememberGlassBackdrop
import kotlinx.coroutines.launch
import java.io.File

// 对话页（P9-1b，照苹果「信息」）：顶部左边圆形返回、右边圆形「⋯」，中间是大头像，头像下面一个药丸形的名字条；
// 中间消息列表倒着排（最新在最底下），往上翻自动接着读更旧的；底部输入栏加「＋」面板、表情面板。
// 消息列表铺满整屏，顶栏和底栏是盖在上面的液态玻璃，消息从下面透出来。
// 回车只是把文字存进去；「回复」按钮才让对方生成回复（P9-1c）。
// 「⋯」或点头像名字条直接打开私聊设置页（ConversationSettingsPage，盖在对话页上的一整页）：搜索聊天记录、自动回复、表情包范围、清空聊天都在那里，
// 点了搜索、自动回复、清空后由这里的弹窗接着处理。
// 表情面板（P9-1d）：点一张直接发出去，面板不收起（照微信），可以连着发。
// 转账（P9-1e、P9-1f）：「＋」面板里的「转账」，点对方发来的转账选收款或退回（ConversationTransfer）。
// 位置、拍一拍（P9-1f）：「＋」面板里的两个图标（ConversationCards）。分享歌曲不在这里手填：真实音乐软件分享进来的走 ChatShare，音乐 App 做好后从那边分享。
// 另外（P9-1f）：双击顶部大头像拍一拍；长按角色发的、我库里没有的表情包可以加进来；点「你撤回了一条消息」能看原文。
// 语音（P9-1g）：输入栏最右边的麦克风按住说话；语音气泡和录音在 ConversationVoice；配了「语音转文字」接口的话，发出后自动转成文字（ai/voice/VoiceTranscriber）
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ConversationScreen(id: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = remember { context.applicationContext as IslandApplication }
    val scope = rememberCoroutineScope()
    val state = remember(id) { ConversationState(app.chatMessageRepository, scope, id) }
    val engine = app.chatReplyEngine
    val scheduler = app.autoReplyScheduler
    val running by engine.running.collectAsState()
    val failures by engine.failures.collectAsState()
    val notices by engine.notices.collectAsState()
    val revision by engine.revision.collectAsState()
    val countdowns by scheduler.countdowns.collectAsState()
    val countdown = countdowns[id]
    val replying = id in running
    val listState = rememberLazyListState()
    val colors = IslandTheme.colors
    val clipboard = LocalClipboardManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val panelState = rememberInputPanelState()
    val stickers = rememberConversationStickers()
    val focusRequester = remember { FocusRequester() }
    val voiceFolder = remember { File(context.mediaDir(), "chat") }
    val unknown = stringResource(R.string.chat_messages_unknown)
    val cancelText = stringResource(R.string.chat_cancel)
    val deleteText = stringResource(R.string.chat_delete)
    val copyText = stringResource(R.string.chat_conv_copy)
    val quoteText = stringResource(R.string.chat_conv_quote)
    val quoteMe = stringResource(R.string.chat_conv_quote_me)
    val quoteGone = stringResource(R.string.chat_conv_quote_gone)
    val pictureText = stringResource(R.string.chat_conv_picture)
    val recallText = stringResource(R.string.chat_conv_recall)
    val recalledMe = stringResource(R.string.chat_conv_recalled_me)
    val name = state.header?.name ?: unknown
    val avatarPath = state.header?.avatarPath.orEmpty()
    val screenWidth = LocalConfiguration.current.screenWidthDp
    val maxBubble = (screenWidth * 0.72f).dp
    val maxImage = (screenWidth * 0.6f).dp
    var editorVisible by remember { mutableStateOf(false) }
    var searchVisible by remember { mutableStateOf(false) }
    var settingsVisible by remember { mutableStateOf(false) }
    var noticeText by remember { mutableStateOf("") }
    var recalledShown by remember { mutableStateOf<MessageEntity?>(null) }
    var keepable by remember { mutableStateOf(false) }
    val backdrop = rememberGlassBackdrop()
    val density = LocalDensity.current
    var topPx by remember { mutableStateOf(0) }
    var bottomPx by remember { mutableStateOf(0) }
    val topBar = with(density) { topPx.toDp() }
    val bottomBar = with(density) { bottomPx.toDp() }

    // 自动回复的设置和各个弹窗
    var chatSettings by remember(id) { mutableStateOf<ChatSettingsEntity?>(null) }
    var autoMenu by remember { mutableStateOf(false) }
    var unitMenu by remember { mutableStateOf(false) }
    var timeForm by remember { mutableStateOf(false) }
    var autoNoticeVisible by remember { mutableStateOf(false) }
    var countdownMenu by remember { mutableStateOf(false) }
    var autoUnit by remember { mutableStateOf(AutoReplyRule.Unit.SECONDS) }
    var autoEnableAfter by remember { mutableStateOf(false) }
    val autoSeconds = chatSettings?.autoReplySeconds
    val autoOn = chatSettings?.autoReply == true && autoSeconds != null
    val waitLabel = when {
        autoSeconds == null -> stringResource(R.string.chat_auto_wait_none)
        autoSeconds % 60 == 0 -> stringResource(R.string.chat_auto_minutes, autoSeconds / 60)
        else -> stringResource(R.string.chat_auto_seconds, autoSeconds)
    }

    LaunchedEffect(id) { state.start() }
    LaunchedEffect(id) { chatSettings = runCatching { scheduler.settings(id) }.getOrNull() }
    DisposableEffect(id) {
        engine.visibleId = id
        onDispose {
            if (engine.visibleId == id) engine.visibleId = 0L
            scheduler.setDraft(id, "")
        }
    }
    LaunchedEffect(revision, state.loaded) { if (state.loaded) state.refresh() }
    LaunchedEffect(notices[id]) { notices[id]?.let { noticeText = it } }

    // 输入框里有没发出的字时，自动回复的倒计时暂停，发出或清空后从头重新计
    LaunchedEffect(state.input) { scheduler.setDraft(id, state.input) }

    LaunchedEffect(countdown == null) { if (countdown == null) countdownMenu = false }

    // 长按的是角色发的表情包、我库里又没有同名的，菜单里才给「加入我的表情包」
    val pressedMessage = state.actionMessage
    LaunchedEffect(pressedMessage?.id) {
        keepable = false
        val m = pressedMessage ?: return@LaunchedEffect
        if (m.kind == MessageKind.STICKER && m.senderType == SenderType.CHAR && m.filePath != null) {
            keepable = !stickers.inLibrary(m.content)
        }
    }

    // 本来就在最底下时，来了新消息跟着滚下去
    val newestId = state.items.firstOrNull()?.id
    LaunchedEffect(newestId) {
        if (listState.firstVisibleItemIndex <= 1) listState.animateScrollToItem(0)
    }

    // 回到最新消息：离得远就一步直接到最新，不再一路滑过去（滑得远时会先停在某个时间戳再跳）；离得近才顺着滑一下
    fun scrollToBottom() {
        scope.launch {
            if (listState.firstVisibleItemIndex > NEAR_BOTTOM_ITEMS) {
                listState.scrollToItem(0)
            } else {
                listState.animateScrollToItem(0)
            }
        }
    }

    // 我又发了新消息：旧的「重试」清掉，自动回复的倒计时从头开始
    fun afterSend() {
        engine.clearFailure(id)
        scheduler.onUserSent(id)
        scrollToBottom()
    }

    // 录好一条语音：存成一条语音消息，记上录音文件的位置；没发出去就把录音删掉。
    // 发出后在后台转成文字（没配「语音转文字」接口就不转），转好了写进这条消息，对话页刷新后气泡下面能展开文字
    fun sendVoice(path: String) {
        scope.launch {
            val sent = app.chatMessageRepository.sendCard(id, MessageKind.VOICE, "")
            if (sent == null) {
                runCatching { File(path).delete() }
            } else {
                app.database.messageDao().update(sent.copy(filePath = path))
                state.refresh()
                ChatRevision.bumpConversations()
                afterSend()
                VoiceTranscriber.run(context, app.database, sent.id, path) { state.refresh() }
            }
        }
    }

    // 转账：发出一笔就和发一条消息一样处理；点收款、退回后把那一条原地换成新状态
    val transfers = remember(id) {
        ConversationTransfers(
            repo = ChatTransferRepository(app.chatMessageRepository, app.walletRepository),
            scope = scope,
            conversationId = id,
            peerName = { state.header?.name.orEmpty() },
            onSent = {
                state.refresh()
                ChatRevision.bumpConversations()
                afterSend()
            },
            onChanged = { updated ->
                val index = state.items.indexOfFirst { it.id == updated.id }
                if (index >= 0) state.items[index] = updated
                ChatRevision.bumpConversations()
            },
        )
    }

    // 位置、拍一拍：发出一条就和发一条消息一样处理
    val cards = remember(id) {
        ConversationCards(
            repo = app.chatMessageRepository,
            scope = scope,
            conversationId = id,
            peerName = { state.header?.name.orEmpty() },
            myName = { app.database.personaDao().current()?.name.orEmpty() },
            onSent = {
                state.refresh()
                ChatRevision.bumpConversations()
                afterSend()
            },
        )
    }

    fun applyAuto(enabled: Boolean, seconds: Int?) {
        scope.launch {
            runCatching { scheduler.apply(id, enabled, seconds) }
            chatSettings = runCatching { scheduler.settings(id) }.getOrNull()
        }
    }

    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        state.sendImages(context, uris) { afterSend() }
    }
    // 面板里的顺序：图片、位置、转账、拍一拍（通话、点外卖做好后插到对应的位置）
    val functionItems = remember(pictureText) {
        listOf(
            FunctionItem(pictureText, InputGlyph.Picture) {
                panelState.close()
                pickImages.launch("image/*")
            },
            FunctionItem("位置", InputGlyph.Location) {
                panelState.close()
                cards.openLocation()
            },
            FunctionItem("转账", InputGlyph.Transfer) {
                panelState.close()
                transfers.openForm()
            },
            FunctionItem("拍一拍", InputGlyph.Pat) {
                panelState.close()
                cards.pat()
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

    CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
        Box(Modifier.fillMaxSize().background(colors.background)) {
            Box(
                Modifier
                    .fillMaxSize()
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
                    modifier = Modifier.fillMaxSize().glassSource(backdrop, colors.background),
                    contentPadding = PaddingValues(top = topBar + 8.dp, bottom = bottomBar + 10.dp),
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
                                val mineRecalled = m.senderType == SenderType.USER
                                ChatSystemLine(
                                    text = if (mineRecalled) {
                                        recalledMe
                                    } else {
                                        stringResource(R.string.chat_conv_recalled_other, name)
                                    },
                                    onClick = if (mineRecalled) ({ recalledShown = m }) else null,
                                )
                            } else if (m.kind == MessageKind.SILENT) {
                                ChatSystemLine(stringResource(R.string.chat_conv_silent, name))
                            } else if (m.kind == MessageKind.PAT) {
                                ChatSystemLine(patText(m))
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
                                    } else if (m.kind == MessageKind.STICKER && m.filePath != null) {
                                        ChatStickerBubble(
                                            path = m.filePath,
                                            flash = flash,
                                            onLongPress = { state.openAction(m) },
                                        )
                                    } else if (m.kind == MessageKind.VOICE) {
                                        ChatVoiceBubble(
                                            path = m.filePath,
                                            text = m.content,
                                            mine = mine,
                                            flash = flash,
                                            onLongPress = { state.openAction(m) },
                                        )
                                    } else if (m.kind == MessageKind.TRANSFER) {
                                        ChatTransferBubble(
                                            content = TransferContent.parse(m.content),
                                            fromMe = mine,
                                            flash = flash,
                                            onClick = { transfers.tap(m) },
                                            onLongPress = { state.openAction(m) },
                                        )
                                    } else if (m.kind == MessageKind.LOCATION) {
                                        ChatLocationBubble(
                                            content = LocationContent.parse(m.content),
                                            flash = flash,
                                            onLongPress = { state.openAction(m) },
                                        )
                                    } else if (m.kind == MessageKind.MUSIC) {
                                        ChatMusicBubble(
                                            content = MusicContent.parse(m.content),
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
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = bottomBar + 12.dp),
                    onClick = { scrollToBottom() },
                )
            }
            Box(Modifier.align(Alignment.TopCenter).onSizeChanged { topPx = it.height }) {
                ConversationNavBar(
                    name = name,
                    subtitle = if (replying) stringResource(R.string.chat_conv_typing) else null,
                    avatarPath = avatarPath,
                    onBack = onBack,
                    onMore = {
                        panelState.close()
                        keyboard?.hide()
                        settingsVisible = true
                    },
                    onPat = { cards.pat() },
                )
            }
            Column(Modifier.align(Alignment.BottomCenter).onSizeChanged { bottomPx = it.height }) {
                if (id in failures && !replying) {
                    ChatRetryRow(
                        text = stringResource(R.string.chat_conv_retry),
                        onClick = {
                            scheduler.cancel(id)
                            engine.reply(id)
                        },
                    )
                }
                val quoting = state.quoting
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Box(Modifier.weight(1f)) {
                        InputBar(
                            value = state.input,
                            onValueChange = { state.input = it },
                            onSend = {
                                state.send { afterSend() }
                                if (panelState.panelOpen) panelState.close()
                            },
                            replyText = stringResource(if (replying) R.string.chat_conv_stop else R.string.chat_conv_reply),
                            replyEnabled = state.loaded,
                            onReply = {
                                scheduler.cancel(id)
                                if (replying) engine.stop(id) else engine.reply(id)
                            },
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
                            onReplyLongPress = if (countdown != null) ({ countdownMenu = true }) else null,
                        )
                    }
                    Box(Modifier.padding(end = 10.dp, bottom = 8.dp)) {
                        VoiceMicButton(folder = voiceFolder, onRecorded = { path -> sendVoice(path) })
                    }
                }
                InputPanelHost(
                    state = panelState,
                    functionItems = functionItems,
                    emoji = {
                        EmojiPanel(
                            onPick = { sticker ->
                                stickers.send(id, sticker) {
                                    state.refresh()
                                    afterSend()
                                }
                            },
                            onImportFile = { stickers.importFile() },
                            onPasteImport = { groupId -> stickers.openPaste(groupId) },
                            onLongPress = { sticker -> stickers.menuTarget = sticker },
                            onGroupLongPress = { group -> stickers.groupTarget = group },
                        )
                    },
                )
            }

            // 长按一条消息：复制（文字）、引用、撤回（我发的、两分钟内，转账不能撤回）、删除（只删本地）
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
                    if (keepable && target.kind == MessageKind.STICKER && target.senderType == SenderType.CHAR) {
                        add(
                            ChoiceItem(
                                title = "加入我的表情包",
                                onClick = {
                                    stickers.keep(target)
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
                    if (state.canRecall(target) && target.kind != MessageKind.TRANSFER) {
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

            // 点「你撤回了一条消息」：看原文，文字可以复制
            val recalled = recalledShown
            val recalledText = recalled?.let { recalledOriginal(it) }.orEmpty()
            IosChoiceDialog(
                visible = recalled != null,
                title = recalledText,
                items = listOf(
                    ChoiceItem(
                        title = copyText,
                        onClick = {
                            clipboard.setText(AnnotatedString(recalledText))
                            recalledShown = null
                        },
                    ),
                ),
                cancelText = stringResource(R.string.chat_conv_ok),
                onDismiss = { recalledShown = null },
            )

            // 私聊设置页（右上角「⋯」）：搜索聊天记录、自动回复、表情包范围、清空聊天。
            // 放在下面各个弹窗前面，这样自动回复、清空的弹窗都盖在它上面
            ConversationSettingsPage(
                visible = settingsVisible,
                conversationId = id,
                autoValue = if (autoOn) waitLabel else stringResource(R.string.chat_auto_off),
                onClose = { settingsVisible = false },
                onSearch = {
                    settingsVisible = false
                    panelState.close()
                    keyboard?.hide()
                    searchVisible = true
                },
                onAuto = { autoMenu = true },
                onClear = { state.askClear() },
            )
            IosConfirmDialog(
                visible = state.clearVisible,
                title = stringResource(R.string.chat_conv_clear_title, name),
                cancelText = cancelText,
                confirmText = stringResource(R.string.chat_conv_clear_confirm),
                onConfirm = {
                    settingsVisible = false
                    engine.stop(id)
                    engine.clearFailure(id)
                    scheduler.cancel(id)
                    state.confirmClear()
                },
                onDismiss = { state.cancelClear() },
                destructive = true,
            )

            // 自动回复：开启、关闭、等待时间。没填时间时开启不了，先让填时间
            IosChoiceDialog(
                visible = autoMenu,
                title = stringResource(R.string.chat_auto_title),
                items = listOf(
                    ChoiceItem(
                        title = stringResource(R.string.chat_auto_on),
                        selected = autoOn,
                        onClick = {
                            autoMenu = false
                            if (autoSeconds == null) {
                                autoEnableAfter = true
                                unitMenu = true
                            } else {
                                applyAuto(true, autoSeconds)
                            }
                        },
                    ),
                    ChoiceItem(
                        title = stringResource(R.string.chat_auto_off),
                        selected = !autoOn,
                        onClick = {
                            autoMenu = false
                            applyAuto(false, autoSeconds)
                        },
                    ),
                    ChoiceItem(
                        title = stringResource(R.string.chat_auto_wait, waitLabel),
                        onClick = {
                            autoMenu = false
                            autoEnableAfter = false
                            unitMenu = true
                        },
                    ),
                ),
                cancelText = cancelText,
                onDismiss = { autoMenu = false },
            )
            IosChoiceDialog(
                visible = unitMenu,
                title = stringResource(R.string.chat_auto_wait, waitLabel),
                items = listOf(
                    ChoiceItem(
                        title = stringResource(R.string.chat_auto_unit_seconds),
                        onClick = {
                            autoUnit = AutoReplyRule.Unit.SECONDS
                            unitMenu = false
                            timeForm = true
                        },
                    ),
                    ChoiceItem(
                        title = stringResource(R.string.chat_auto_unit_minutes),
                        onClick = {
                            autoUnit = AutoReplyRule.Unit.MINUTES
                            unitMenu = false
                            timeForm = true
                        },
                    ),
                ),
                cancelText = cancelText,
                onDismiss = { unitMenu = false },
            )
            IosFormDialog(
                visible = timeForm,
                title = stringResource(
                    if (autoUnit == AutoReplyRule.Unit.SECONDS) R.string.chat_auto_ask_seconds else R.string.chat_auto_ask_minutes,
                ),
                fields = listOf(FormField(label = stringResource(R.string.chat_auto_field), number = true, maxLength = 4)),
                values = listOf(""),
                saveText = stringResource(R.string.chat_auto_save),
                cancelText = cancelText,
                onSave = { values ->
                    timeForm = false
                    val seconds = AutoReplyRule.toSeconds(values.firstOrNull().orEmpty(), autoUnit)
                    if (seconds == null) {
                        autoNoticeVisible = true
                    } else {
                        applyAuto(autoEnableAfter || autoOn, seconds.toInt())
                    }
                },
                onDismiss = { timeForm = false },
            )
            IosConfirmDialog(
                visible = autoNoticeVisible,
                title = stringResource(R.string.chat_auto_invalid),
                cancelText = cancelText,
                confirmText = stringResource(R.string.chat_conv_ok),
                onConfirm = { autoNoticeVisible = false },
                onDismiss = { autoNoticeVisible = false },
            )

            // 自动回复倒计时中长按「回复」：立即回复、取消这次倒计时
            IosChoiceDialog(
                visible = countdownMenu && countdown != null,
                title = stringResource(R.string.chat_auto_title),
                items = listOf(
                    ChoiceItem(
                        title = stringResource(R.string.chat_auto_now),
                        onClick = {
                            countdownMenu = false
                            scheduler.cancel(id)
                            engine.reply(id)
                        },
                    ),
                    ChoiceItem(
                        title = stringResource(R.string.chat_auto_cancel_count),
                        onClick = {
                            countdownMenu = false
                            scheduler.cancel(id)
                        },
                    ),
                ),
                cancelText = cancelText,
                onDismiss = { countdownMenu = false },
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

            // 表情包：长按菜单、分组改名、粘贴导入弹窗、导入进度（盖在最上面）
            ConversationStickerLayer(stickers)

            // 转账：填写弹窗、收款退回弹窗、支付密码页
            ConversationTransferLayer(transfers)

            // 位置：选择和填写弹窗、提示条
            ConversationCardsLayer(cards)
        }
    }
}

// 离最新消息还剩这么多条以内才顺着滑回去，再远就一步直接到最新
private const val NEAR_BOTTOM_ITEMS = 8

// 居中一行的系统提示（撤回、已读不回、拍一拍），气泡的连续分组在这里断开
private fun isSystemLine(m: MessageEntity): Boolean =
    m.kind == MessageKind.RECALLED || m.kind == MessageKind.SILENT || m.kind == MessageKind.PAT

// 专门的气泡还没做的类型，先用带方括号的文字显示（表情包只有找不到图时才走这里）
private fun bubbleText(m: MessageEntity): String = when (m.kind) {
    MessageKind.IMAGE -> "[图片] ${m.content}"
    MessageKind.STICKER -> "[表情] ${m.content}"
    else -> m.content
}

// 我撤回的那条原来是什么。撤回后类型记成「已撤回」，原文还留着：带文件的按内容分出语音、图片和表情包
private fun recalledOriginal(m: MessageEntity): String = when {
    m.filePath == null -> m.content.replace('|', ' ')
    m.filePath.endsWith(".m4a") -> "[语音]"
    Regex("^\\d+x\\d+").containsMatchIn(m.content) -> "[图片]"
    else -> "[表情] ${m.content}"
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
