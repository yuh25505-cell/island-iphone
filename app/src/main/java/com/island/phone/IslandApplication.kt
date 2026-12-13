package com.island.phone

import android.app.Application
import com.island.phone.ai.context.ContextReader
import com.island.phone.ai.context.ContextReaders
import com.island.phone.ai.memory.embed.DbMigrationStore
import com.island.phone.ai.memory.embed.EmbeddingMigration
import com.island.phone.ai.memory.embed.EmbeddingRunner
import com.island.phone.ai.memory.embed.EmbeddingScheduler
import com.island.phone.ai.memory.retrieve.MemoryScopeFilter
import com.island.phone.ai.memory.summarize.MemorySummarizer
import com.island.phone.ai.memory.write.MemoryWriter
import com.island.phone.app.chat.conversation.reply.AutoReplyScheduler
import com.island.phone.app.chat.conversation.reply.ChatMemoryTrigger
import com.island.phone.app.chat.conversation.reply.ChatReplyEngine
import com.island.phone.app.chat.conversation.reply.SystemAutoReplyWakeup
import com.island.phone.data.character.CharacterCleanups
import com.island.phone.data.character.CharacterDeleteRegistry
import com.island.phone.data.character.CharacterRepository
import com.island.phone.data.character.PersonaRepository
import com.island.phone.data.character.RelationRepository
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.preset.PresetBootstrap
import com.island.phone.data.preset.PresetRepository
import com.island.phone.data.repo.ChatMessageRepository
import com.island.phone.data.repo.ConversationRepository
import com.island.phone.data.repo.MessageRepository
import com.island.phone.data.repo.WalletRepository
import com.island.phone.data.settings.ApiKind
import com.island.phone.data.settings.ApiStore
import com.island.phone.data.settings.EmbeddingPrefsStore
import com.island.phone.data.settings.MemorySettingsStore
import com.island.phone.data.settings.MemorySummaryPrefsStore
import com.island.phone.data.settings.SystemPrefsStore
import com.island.phone.data.sticker.StickerRepository
import com.island.phone.data.worldbook.WorldbookRepository
import com.island.phone.net.ChatClient
import com.island.phone.net.RawReplySaver
import com.island.phone.net.ReplyGuard
import com.island.phone.service.AppForeground
import com.island.phone.service.ReplyTaskManager
import com.island.phone.system.backup.BackupManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class IslandApplication : Application() {
    lateinit var appForeground: AppForeground
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: IslandDatabase by lazy { IslandDatabase.build(this) }
    val messageRepository: MessageRepository by lazy { MessageRepository(database.messageDao()) }

    // 聊天会话列表的存取（P9-1a）：读列表、发起私聊、置顶、删除
    val conversationRepository: ConversationRepository by lazy { ConversationRepository(database) }

    // 对话页的存取（P9-1b）：翻页、发文字、撤回、删除、清空、清未读
    val chatMessageRepository: ChatMessageRepository by lazy { ChatMessageRepository(database) }

    // 表情包库（P9-1d）：分组和表情包的增删改移、导入 docx / json 文件、发进聊天时复制一份
    val stickerRepository: StickerRepository by lazy { StickerRepository(this, database) }

    // 钱包（P9-1e）：余额和流水
    val walletRepository: WalletRepository by lazy { WalletRepository(database) }
    val backupManager: BackupManager by lazy { BackupManager(this, database) }
    private val rawReplySaver: RawReplySaver by lazy { RawReplySaver(this) }
    val chatClient: ChatClient by lazy {
        ChatClient(onReply = { config, text -> rawReplySaver.save(config, text) })
    }
    val replyTaskManager: ReplyTaskManager by lazy { ReplyTaskManager(this, chatClient, appForeground) }

    // 预设的读写入口（P4-1）：新建、复制、改名、删除、条目编辑拖动、历史撤销、恢复默认、导入导出
    val presetRepository: PresetRepository by lazy { PresetRepository(database) }

    // 世界书的读写入口（P5-1）：世界书、分类、条目的新建、编辑、拖动、复制、删除
    val worldbookRepository: WorldbookRepository by lazy { WorldbookRepository(database) }

    // 删除角色时要一起清掉的东西都登记在这里，先登记记忆和世界书挂载，后面各模块自己再加
    val characterDeleteRegistry: CharacterDeleteRegistry by lazy {
        CharacterDeleteRegistry().also { CharacterCleanups.registerBuiltIn(it, database) }
    }
    val characterRepository: CharacterRepository by lazy {
        CharacterRepository(database, characterDeleteRegistry)
    }
    val personaRepository: PersonaRepository by lazy { PersonaRepository(database) }
    val relationRepository: RelationRepository by lazy { RelationRepository(database) }

    // 所有会让模型生成内容的地方，都从这里读资料（P3-2）。
    // 总结自定义补充从屿年「记忆设置」里读（P8-7，按角色各存各的）
    val contextReader: ContextReader by lazy { ContextReaders.standard(database, MemorySettingsStore(this)) }

    // 记忆总结（P6-2）：按预设拼提示词、调记忆总结接口、校验，候选和失败都进任务队列
    val memorySummarizer: MemorySummarizer by lazy {
        val apiStore = ApiStore(this)
        val prefs = SystemPrefsStore(this)
        MemorySummarizer(
            db = database,
            presets = presetRepository,
            reader = contextReader,
            guard = ReplyGuard(
                send = { config, request -> chatClient.chat(config, request) },
                autoRetry = { prefs.autoRetry.first() },
                // 降档后成功了，把这个接口的档位记成更低的一档
                onDowngrade = { _, tier ->
                    val current = apiStore.kindConfigs.first()[ApiKind.MEMORY]
                    if (current != null) apiStore.saveProbedTier(ApiKind.MEMORY, tier, current)
                },
            ),
            apiConfig = { apiStore.configFor(ApiKind.MEMORY) },
        )
    }

    // 聊天回复（P9-1c）：活在整个软件里，切页面不丢回复
    val chatReplyEngine: ChatReplyEngine by lazy {
        val apiStore = ApiStore(this)
        val prefs = SystemPrefsStore(this)
        ChatReplyEngine(
            context = this,
            db = database,
            presets = presetRepository,
            reader = contextReader,
            messages = chatMessageRepository,
            guard = ReplyGuard(
                send = { config, request -> chatClient.chat(config, request) },
                autoRetry = { prefs.autoRetry.first() },
                onDowngrade = { _, tier ->
                    val current = apiStore.kindConfigs.first()[ApiKind.CHAT]
                    if (current != null) apiStore.saveProbedTier(ApiKind.CHAT, tier, current)
                },
            ),
            apiConfig = { apiStore.configFor(ApiKind.CHAT) },
            tasks = replyTaskManager,
            foreground = appForeground,
            scope = appScope,
            onBatchLanded = { charId -> chatMemoryTrigger.afterBatch(charId) },
        )
    }

    // 整批回复落库后判断要不要自动总结进记忆（P9-1c 第 11 步）：条数、时间都取自屿年记忆设置里用户填的数字
    val chatMemoryTrigger: ChatMemoryTrigger by lazy {
        val prefs = MemorySummaryPrefsStore(this)
        ChatMemoryTrigger(
            db = database,
            rule = { charId -> prefs.get(MemoryOwnerScope.CHARACTER, charId) },
            summarize = { input -> memorySummarizer.summarize(input) },
            write = { taskId -> memoryWriter.write(taskId) },
        )
    }

    // 自动回复倒计时（P9-1c）：我发了消息开始计时，到点没人点「回复」就自动让对方回复；到点时间存在会话设置里，重启后接上
    val autoReplyScheduler: AutoReplyScheduler by lazy {
        AutoReplyScheduler(
            db = database,
            scope = appScope,
            isRunning = { id -> id in chatReplyEngine.running.value },
            fire = { id -> chatReplyEngine.reply(id) },
            wakeup = SystemAutoReplyWakeup(this),
            hold = { key, block -> replyTaskManager.keepAlive(key) { block() } },
        )
    }

    // 向量化（P6-5）：后台把「待向量化」的记忆送去向量接口，联网时才跑，失败不影响别的功能
    val embeddingRunner: EmbeddingRunner by lazy {
        EmbeddingRunner(database, ApiStore(this), EmbeddingPrefsStore(this))
    }
    val embeddingScheduler: EmbeddingScheduler by lazy { EmbeddingScheduler(this) }

    // 换向量模型的重建流程（P7-4），给屿年的向量页用：开始、暂停、取消、抽样对比、确认切换
    val embeddingMigration: EmbeddingMigration by lazy {
        EmbeddingMigration(
            store = DbMigrationStore(database),
            state = EmbeddingPrefsStore(this),
            clock = { System.currentTimeMillis() },
            wake = { embeddingScheduler.kick() },
        )
    }

    // 记忆写入（P6-6）：把任务队列里校验过的候选在一个事务里写进记忆表，写完叫醒后台向量化
    val memoryWriter: MemoryWriter by lazy {
        MemoryWriter(database, afterCommit = { embeddingScheduler.kick() })
    }

    // 记忆权限过滤（P7-1）：检索的第一层，先算出这一轮能读哪些记忆，再去搜
    val memoryScopeFilter: MemoryScopeFilter by lazy { MemoryScopeFilter(database) }

    override fun onCreate() {
        super.onCreate()
        appForeground = AppForeground(this)
        // 预设表是空的就写入官方预设；旧条目名换成定稿编号。失败了下次启动再试
        appScope.launch { runCatching { PresetBootstrap(database).run() } }
        // 启动时叫一次后台向量化，把上次没跑完的补上
        appScope.launch { runCatching { embeddingScheduler.kick() } }
        // 自动回复：把上次没走完的倒计时接上，已经过点的马上触发一次
        appScope.launch { runCatching { autoReplyScheduler.restore() } }
    }
}
