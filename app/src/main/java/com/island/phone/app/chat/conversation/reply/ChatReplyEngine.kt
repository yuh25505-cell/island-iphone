package com.island.phone.app.chat.conversation.reply

import android.content.Context
import android.os.SystemClock
import com.island.phone.IslandApplication
import com.island.phone.ai.context.ContextReadRequest
import com.island.phone.ai.context.ContextReader
import com.island.phone.ai.context.ContextScenes
import com.island.phone.ai.context.modules.RecentChatModule
import com.island.phone.ai.parse.ChatArrayParser
import com.island.phone.ai.parse.ChatContext
import com.island.phone.ai.parse.ChatScene
import com.island.phone.ai.parse.HistoryLine
import com.island.phone.ai.parse.SilentRead
import com.island.phone.ai.prompt.OrderedPromptAssembler
import com.island.phone.ai.prompt.PromptContext
import com.island.phone.ai.prompt.StickerInfo
import com.island.phone.ai.prompt.StickerSet
import com.island.phone.ai.vision.VisionRecognizer
import com.island.phone.app.chat.ChatRevision
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.MessageEntity
import com.island.phone.data.db.MessageKind
import com.island.phone.data.db.SenderType
import com.island.phone.data.db.chat.ConversationType
import com.island.phone.data.db.chat.StickerScope
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.sticker.StickerEntity
import com.island.phone.data.preset.PresetRepository
import com.island.phone.data.repo.ChatMessageRepository
import com.island.phone.data.repo.ChatTransferRepository
import com.island.phone.data.repo.LocationContent
import com.island.phone.data.repo.MusicContent
import com.island.phone.data.repo.PatContent
import com.island.phone.data.repo.TransferContent
import com.island.phone.data.repo.TransferStatus
import com.island.phone.net.ApiConfig
import com.island.phone.net.ChatMessage
import com.island.phone.net.ChatRequest
import com.island.phone.net.ChatRole
import com.island.phone.net.GuardedResult
import com.island.phone.net.OutputStructures
import com.island.phone.net.ReplyGuard
import com.island.phone.service.AppForeground
import com.island.phone.service.BannerHandoff
import com.island.phone.service.ReplyNotifier
import com.island.phone.service.ReplyTrace
import com.island.phone.service.ReplyTaskManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.island.phone.ai.parse.ChatMessage as ParsedMessage
import com.island.phone.ai.parse.StickerInfo as ParsedSticker

// P9-1c 回复整条链路：读资料 → 按聊天预设拼提示词 → 请求 → 解析 → 一条条写进数据库。
// 活在整个软件里，切页面、切后台都继续；界面只看数据库和这里的状态。
// 表情包（P9-1j、P9-1f）：发给角色的表情包清单按这个会话「能发哪些」的设置过滤；解析时拿同一份清单按名字找图，
// 找到的复制一份进聊天图片文件夹显示成图片；清单里没有的整项丢掉。
// 转账（P9-1e）：角色发来的转账存成转账气泡；角色收下或退回我的转账，改那笔的状态，退回时钱回到我的钱包。
// 位置、拍一拍、分享歌曲（P9-1f）：存成专门的卡片消息
class ChatReplyEngine(
    private val context: Context,
    private val db: IslandDatabase,
    private val presets: PresetRepository,
    private val reader: ContextReader,
    private val messages: ChatMessageRepository,
    private val guard: ReplyGuard,
    private val apiConfig: suspend () -> ApiConfig?,
    private val tasks: ReplyTaskManager,
    private val foreground: AppForeground,
    scope: CoroutineScope,
    // 整批回复写进数据库后通知记忆总结去判断要不要触发（参数是角色编号）
    private val onBatchLanded: suspend (charId: Long) -> Unit = {},
) {
    private val gate = ReplyGate<Long>(scope)
    val running: StateFlow<Set<Long>> = gate.running
    val failures: StateFlow<Map<Long, String>> = gate.failures
    private val vision by lazy { VisionRecognizer(context) }
    private val stickers by lazy { (context.applicationContext as IslandApplication).stickerRepository }
    private val transfers by lazy {
        ChatTransferRepository(messages, (context.applicationContext as IslandApplication).walletRepository)
    }

    // 需要用户去设置的问题（没填接口、没有人设等），弹窗告诉用户
    private val _notices = MutableStateFlow<Map<Long, String>>(emptyMap())
    val notices: StateFlow<Map<Long, String>> = _notices.asStateFlow()

    // 每写进一条消息加一，对话页看到变化就去数据库读新的
    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    // 正打开着的对话页的会话编号，0 表示没有。打开某个对话时，系统通知栏里这个对话的通知一起清掉
    @Volatile
    var visibleId = 0L
        set(value) {
            field = value
            if (value != 0L) ReplyNotifier.cancel(context, taskId(value))
        }

    fun reply(conversationId: Long) {
        dismissNotice(conversationId)
        gate.start(conversationId) {
            tasks.keepAlive(taskId(conversationId)) { traced(conversationId) { generate(conversationId) } }
        }
    }

    fun stop(conversationId: Long) = gate.stop(conversationId)

    fun clearFailure(conversationId: Long) = gate.clearFailure(conversationId)

    fun dismissNotice(conversationId: Long) {
        _notices.update { it - conversationId }
    }

    private fun taskId(conversationId: Long) = "chat:$conversationId"

    private fun trace(text: String) = ReplyTrace.log(context, text)

    // 回复全程记录：开始、结束，以及每秒一次的心跳，发现一秒的等待实际过了好几秒就记下来（说明软件被系统冻住了）
    private suspend fun traced(conversationId: Long, block: suspend () -> Unit) = coroutineScope {
        val began = SystemClock.elapsedRealtime()
        trace("开始回复 会话=$conversationId 在前台=${foreground.isForeground}")
        val beat = launch {
            var last = SystemClock.elapsedRealtime()
            while (true) {
                delay(1000)
                val now = SystemClock.elapsedRealtime()
                if (now - last > 3000) {
                    trace("被冻住 1秒的等待实际过了${(now - last) / 1000}秒 在前台=${foreground.isForeground}")
                }
                last = now
            }
        }
        try {
            block()
            trace("回复结束 共${(SystemClock.elapsedRealtime() - began) / 1000}秒")
        } catch (e: Exception) {
            trace("回复中断 ${e.javaClass.simpleName} ${e.message.orEmpty().take(80)}")
            throw e
        } finally {
            beat.cancel()
        }
    }

    private fun visible(conversationId: Long) = visibleId == conversationId && foreground.isForeground

    private fun stopWith(conversationId: Long, text: String): Nothing {
        _notices.update { it + (conversationId to text) }
        error(text)
    }

    private suspend fun generate(conversationId: Long) {
        val row = messages.header(conversationId) ?: return
        if (row.conversation.type != ConversationType.PRIVATE) stopWith(conversationId, "群聊还没做好")
        val config = apiConfig()
        if (config == null || config.baseUrl.isBlank() || config.model.isBlank()) {
            stopWith(conversationId, "还没有设置聊天接口")
        }
        val character = db.characterDao().byId(row.conversation.targetId)
            ?: stopWith(conversationId, "找不到这个角色")
        val persona = db.personaDao().current() ?: stopWith(conversationId, "还没有设置我的人设")
        val bundle = presets.presetFor(PresetScene.CHAT) ?: stopWith(conversationId, "还没有聊天预设")

        // 我发的照片、表情包还没识别过的，先识别好再读聊天记录
        describePhotos(conversationId)
        describeStickers(conversationId)

        // 这个会话里角色能发哪些表情包（私聊设置里选，默认全部都能发）
        val stickerScope = StickerScope.of(db.conversationDao().settingsOf(conversationId))
        val allowedStickers = stickers.all().filter { stickerScope.allows(it) }
        val stickerSet = StickerSet(
            items = allowedStickers.map { StickerInfo(it.name, it.description) },
            vision = stickers.canRecognize(),
        )

        val read = reader.read(
            ContextReadRequest(
                appId = "chat",
                sceneId = ContextScenes.CHAT,
                taskType = TASK,
                characterId = character.id,
                userPersonaId = persona.id,
                presetId = bundle.profile.id,
                includeRecentContext = true,
            ),
        )
        val prompt = OrderedPromptAssembler.assemble(
            items = bundle.items,
            result = read,
            taskKey = TASK,
            context = PromptContext(charName = character.name, userName = persona.name),
            stickers = stickerSet,
        )
        if (prompt.items.isEmpty()) stopWith(conversationId, "聊天预设里没有打开的条目")

        val recent = messages.latest(conversationId, CHECK_WINDOW).asReversed()
        val history = recent.filter { it.kind == MessageKind.TEXT }.map {
            HistoryLine(if (it.senderType == SenderType.USER) persona.name else character.name, it.content)
        }
        val parseContext = ChatContext.single(
            ChatScene.PRIVATE,
            character.name,
            persona.name,
            history,
            allowedStickers.map { ParsedSticker(it.name, it.description) },
        )

        trace("发出请求 在前台=${foreground.isForeground}")
        val asked = SystemClock.elapsedRealtime()
        val outcome = guard.generate(
            config,
            ChatRequest(
                messages = listOf(ChatMessage(ChatRole.USER, prompt.text)),
                structure = OutputStructures.CHAT_MESSAGES,
            ),
        ) { raw -> ChatArrayParser.parse(raw, parseContext) }

        trace("请求返回 用了${(SystemClock.elapsedRealtime() - asked) / 1000}秒 在前台=${foreground.isForeground}")
        when (outcome) {
            is GuardedResult.Failed -> {
                trace("请求失败 ${outcome.message.take(80)}")
                error(outcome.message)
            }
            is GuardedResult.Success -> {
                write(conversationId, character.name, outcome.value, recent, allowedStickers)
                // 总结出问题不能影响这次回复
                runCatching { onBatchLanded(character.id) }
            }
        }
    }

    // 只看会带进聊天记录的最近几条；识别成功后把描述接在「宽x高」后面，以后不重复识别
    private suspend fun describePhotos(conversationId: Long) {
        if (vision.config() == null) return
        val pending = messages.latest(conversationId, RecentChatModule.DEFAULT_COUNT).filter {
            it.senderType == SenderType.USER && it.kind == MessageKind.IMAGE && PHOTO_SIZE.matches(it.content)
        }
        for (photo in pending.asReversed()) {
            val path = photo.filePath ?: continue
            val description = vision.photo(path)
            if (description.isEmpty()) continue
            // 重新读一遍，识别途中撤回或删掉的不动
            val now = db.messageDao().byId(photo.id) ?: continue
            if (now.kind == MessageKind.IMAGE) {
                db.messageDao().update(now.copy(content = now.content + "x" + description))
                changed()
            }
        }
    }

    // 我发出去的表情包，发了哪张才认哪张；认过的记在表情包库里，不重复认
    private suspend fun describeStickers(conversationId: Long) {
        if (vision.config() == null) return
        messages.latest(conversationId, RecentChatModule.DEFAULT_COUNT)
            .filter { it.senderType == SenderType.USER && it.kind == MessageKind.STICKER }
            .distinctBy { it.content }
            .asReversed()
            .forEach { stickers.describeSent(it.filePath, it.content) }
    }

    // library 是角色这次能发的表情包，按名字找到图。
    // 开着「模拟真人打字速度」时，每条按长短和情绪「打」一会儿才出现；没在看这个对话页时，出现一条就弹一条系统通知
    private suspend fun write(
        conversationId: Long,
        name: String,
        replies: List<ParsedMessage>,
        recent: List<MessageEntity>,
        library: List<StickerEntity>,
    ) {
        var landed = 0
        val rhythm = TypingPace.newRhythm()
        for (reply in replies) {
            // 每条都重新读开关，打字途中关掉也马上生效
            val typing = db.conversationDao().settingsOf(conversationId)?.humanTyping != false
            if (reply is ParsedMessage.Recall) {
                if (typing) delay(TypingPace.RECALL_MS)
                messages.recallLatestFromChar(conversationId)
                changed()
                continue
            }
            // 角色收下或退回我最近的一笔转账：改那笔的状态，不单独发一条消息
            if (reply is ParsedMessage.TransferReply) {
                transfers.settleMine(conversationId, reply.accept, name)
                changed()
                continue
            }
            val content = contentOf(reply, name) ?: continue
            if (reply !is SilentRead) {
                if (typing) {
                    val typed = reply is ParsedMessage.Text || reply is ParsedMessage.Quote
                    val steps = TypingPace.plan(content.first, content.second, typed, first = landed == 0, rhythm = rhythm)
                    trace("第${landed + 1}条 ${content.second.length}字 排了${steps.sumOf { it.ms }}毫秒 在前台=${foreground.isForeground}")
                    act(conversationId, steps)
                } else if (landed > 0 && !visible(conversationId)) {
                    // 关掉模拟打字时也稍微隔一下，通知的先后顺序才不会乱
                    delay(INSTANT_GAP_MS)
                }
            }
            val quotedId = if (reply is ParsedMessage.Quote) {
                recent.lastOrNull { it.kind == MessageKind.TEXT && it.content.contains(reply.quote) }?.id ?: 0L
            } else {
                0L
            }
            // 表情包：先把图复制一份进聊天图片文件夹，写完消息后记上图片位置
            val stickerPath = if (reply is ParsedMessage.Emoji) {
                library.firstOrNull { it.name == reply.name }?.let { stickers.copyForChat(it) }
            } else {
                null
            }
            val inserted = messages.insertReply(conversationId, content.first, content.second, quotedId)
            if (inserted == null) {
                stickerPath?.let { runCatching { File(it).delete() } }
                return
            }
            val saved = if (stickerPath != null) {
                inserted.copy(filePath = stickerPath).also { db.messageDao().update(it) }
            } else {
                inserted
            }
            if (reply !is SilentRead) {
                landed++
                trace("第${landed}条已写入 在页面上=${visible(conversationId)} 通知开着=${ReplyNotifier.enabled(context)}")
                if (!visible(conversationId)) {
                    // 出现一条记一条未读，列表上的数字和弹窗对得上
                    db.conversationDao().addUnread(conversationId, 1)
                    if (ReplyNotifier.enabled(context)) {
                        BannerHandoff.quiet(context)
                        ReplyNotifier.notifyMessage(
                            context,
                            taskId(conversationId),
                            name,
                            ChatMessageRepository.previewOf(saved, name),
                        )
                        trace("第${landed}条通知已发出")
                    }
                }
            }
            changed()
        }
    }

    // 照着排好的节奏等：停顿的那几段把「正在输入」收起来；中途点停止也要复原
    private suspend fun act(conversationId: Long, steps: List<TypingStep>) {
        try {
            for (step in steps) {
                TypingHint.set(conversationId, !step.showTyping)
                delay(step.ms)
            }
        } finally {
            TypingHint.set(conversationId, false)
        }
    }

    private suspend fun changed() {
        _revision.update { it + 1 }
        withContext(Dispatchers.Main) { ChatRevision.bumpConversations() }
    }

    // 每种回复存成什么。转账、位置、拍一拍、分享歌曲都已经是专门的气泡（转账金额按「分」存，金额不是正数的整项丢掉）；
    // 通话、点外卖等要等 P9-1f 的后面几步，现在先存成带方括号的文字。
    // name 是角色名字：拍一拍拍的人缺省或者写成别人时，私聊里拍的人一定是角色自己
    private fun contentOf(reply: ParsedMessage, name: String): Pair<Int, String>? = when (reply) {
        is ParsedMessage.Text -> MessageKind.TEXT to reply.text
        is ParsedMessage.Quote -> MessageKind.TEXT to reply.text
        is ParsedMessage.Image -> MessageKind.IMAGE to reply.description
        is ParsedMessage.Emoji -> MessageKind.STICKER to reply.name
        is ParsedMessage.Voice -> MessageKind.VOICE to reply.text
        is ParsedMessage.Transfer -> {
            val cents = Math.round(reply.amount * 100)
            if (cents <= 0L) {
                null
            } else {
                MessageKind.TRANSFER to TransferContent(cents, TransferStatus.PENDING, reply.note.trim()).encode()
            }
        }
        is ParsedMessage.Location -> {
            val place = reply.name.orEmpty().trim()
            if (place.isEmpty()) {
                null
            } else {
                MessageKind.LOCATION to LocationContent(place, reply.address.orEmpty().trim()).encode()
            }
        }
        is ParsedMessage.Pat -> {
            val target = reply.target.orEmpty().trim()
            if (target.isEmpty()) {
                null
            } else {
                MessageKind.PAT to PatContent(name, target).encode()
            }
        }
        is ParsedMessage.Music -> {
            val title = reply.title.orEmpty().trim()
            if (title.isEmpty()) {
                null
            } else {
                MessageKind.MUSIC to MusicContent(title, reply.artist.orEmpty().trim(), reply.note.orEmpty().trim()).encode()
            }
        }
        is ParsedMessage.Call -> MessageKind.TEXT to if (reply.video) "[视频通话]" else "[语音通话]"
        is ParsedMessage.Delivery ->
            MessageKind.TEXT to "[外卖] ${reply.shop} ${reply.items.joinToString("、")} ${reply.note}".trim()
        is SilentRead -> MessageKind.SILENT to reply.thought
        is ParsedMessage.TransferReply, is ParsedMessage.Recall -> null
    }

    private companion object {
        const val TASK = "chat"

        // 核对引用原话时往回看的条数
        const val CHECK_WINDOW = 60

        // 关掉模拟打字、又没在看对话页时，两条消息之间隔多久（毫秒）
        const val INSTANT_GAP_MS = 600L

        // 还没识别过的照片，content 只有「宽x高」
        val PHOTO_SIZE = Regex("\\d+x\\d+")
    }
}
