package com.island.phone

import android.app.Application
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.preset.PresetMigrator
import com.island.phone.data.repo.MessageRepository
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

    override fun onCreate() {
        super.onCreate()
        appForeground = AppForeground(this)
        // 旧预设搬进新表，只搬一次，失败了下次启动再试
        appScope.launch { presetMigrator.runIfNeeded() }
    }
}
