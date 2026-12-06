package com.island.phone

import android.app.Application
import com.island.phone.ai.context.ContextReader
import com.island.phone.ai.context.ContextReaders
import com.island.phone.data.character.CharacterCleanups
import com.island.phone.data.character.CharacterDeleteRegistry
import com.island.phone.data.character.CharacterRepository
import com.island.phone.data.character.PersonaRepository
import com.island.phone.data.character.RelationRepository
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.preset.PresetMigrator
import com.island.phone.data.preset.PresetRepository
import com.island.phone.data.repo.MessageRepository
import com.island.phone.data.worldbook.WorldbookRepository
import com.island.phone.net.ChatClient
import com.island.phone.net.RawReplySaver
import com.island.phone.service.AppForeground
import com.island.phone.service.ReplyTaskManager
import com.island.phone.system.backup.BackupManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class IslandApplication : Application() {
    lateinit var appForeground: AppForeground
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: IslandDatabase by lazy { IslandDatabase.build(this) }
    val messageRepository: MessageRepository by lazy { MessageRepository(database.messageDao()) }
    val backupManager: BackupManager by lazy { BackupManager(this, database) }
    private val rawReplySaver: RawReplySaver by lazy { RawReplySaver(this) }
    val chatClient: ChatClient by lazy {
        ChatClient(onReply = { config, text -> rawReplySaver.save(config, text) })
    }
    val replyTaskManager: ReplyTaskManager by lazy { ReplyTaskManager(this, chatClient, appForeground) }
    val presetMigrator: PresetMigrator by lazy {
        PresetMigrator(this, database.presetMigrationDao()) { backupManager.autoBackup() != null }
    }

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

    // 所有会让模型生成内容的地方，都从这里读资料（P3-2）
    val contextReader: ContextReader by lazy { ContextReaders.standard(database) }

    override fun onCreate() {
        super.onCreate()
        appForeground = AppForeground(this)
        // 旧预设搬进新表，只搬一次，失败了下次启动再试
        appScope.launch { presetMigrator.runIfNeeded() }
    }
}
