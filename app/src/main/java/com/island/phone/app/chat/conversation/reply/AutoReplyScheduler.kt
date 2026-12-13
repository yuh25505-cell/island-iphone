package com.island.phone.app.chat.conversation.reply

import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.chat.ChatSettingsEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// 一个会话正在走的倒计时：到点时间，和这一轮一共要等多久（界面画细环用）
class AutoReplyCountdown(val dueAt: Long, val totalMs: Long)

// P9-1c 自动回复倒计时：谁发了消息就开始计时，到点没人点过「回复」就自动让对方回复。
// 规则（输入框有字就暂停、到点要不要触发）在 AutoReplyRule 里，这里负责计时、存到点时间、重启后接上。
// 到点时间存在会话设置里，所以杀掉软件重新打开，倒计时还在，已经过点的立即触发一次
class AutoReplyScheduler(
    private val db: IslandDatabase,
    private val scope: CoroutineScope,
    private val isRunning: (Long) -> Boolean,
    private val fire: (Long) -> Unit,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val wakeup: AutoReplyWakeup? = null,
    // 倒计时期间挂着后台保活，不然切到别的软件后会被系统冻住，要点开软件才会回复
    private val hold: suspend (String, suspend () -> Unit) -> Unit = { _, block -> block() },
) {
    private val lock = Any()

    // 想要计时的会话 → 要等多少毫秒
    private val armed = HashMap<Long, Long>()
    private val drafts = HashMap<Long, String>()
    private val jobs = HashMap<Long, Job>()

    private val _countdowns = MutableStateFlow<Map<Long, AutoReplyCountdown>>(emptyMap())
    val countdowns: StateFlow<Map<Long, AutoReplyCountdown>> = _countdowns.asStateFlow()

    private val dao get() = db.conversationDao()

    suspend fun settings(id: Long): ChatSettingsEntity? = dao.settingsOf(id)

    // 改开关和等待秒数。没填秒数时开关一定是关的
    suspend fun apply(id: Long, enabled: Boolean, seconds: Int?) {
        dao.insertSettings(ChatSettingsEntity(conversationId = id))
        dao.updateAutoReply(id, enabled && seconds != null, seconds)
        cancel(id)
    }

    // 我发出了一条消息：从头开始计时（开关关着或没填时间就不计）
    fun onUserSent(id: Long) {
        scope.launch {
            val settings = runCatching { dao.settingsOf(id) }.getOrNull() ?: return@launch
            val seconds = settings.autoReplySeconds
            if (!settings.autoReply || seconds == null) return@launch
            synchronized(lock) {
                armed[id] = seconds * 1000L
                restartLocked(id)
            }
        }
    }

    // 输入框里的字变了：有字就暂停，清空或发出后从头重新计
    fun setDraft(id: Long, text: String) {
        synchronized(lock) {
            val wasEmpty = drafts[id].isNullOrEmpty()
            if (text.isEmpty()) drafts.remove(id) else drafts[id] = text
            if (wasEmpty != text.isEmpty() && armed.containsKey(id)) restartLocked(id)
        }
    }

    // 我点了「回复」、取消倒计时、关了开关、清空聊天：这一轮不再计时
    fun cancel(id: Long) {
        synchronized(lock) {
            armed.remove(id)
            jobs.remove(id)?.cancel()
            removeCountdownLocked(id)
        }
        saveDue(id, null)
    }

    // 软件启动时调用：把上次没走完的倒计时接上，已经过点的马上触发
    fun restore() {
        scope.launch {
            val pending = runCatching { dao.pendingAutoReplies() }.getOrDefault(emptyList())
            for (settings in pending) {
                val seconds = settings.autoReplySeconds ?: continue
                val due = settings.autoReplyDueAt ?: continue
                wakeup?.schedule(settings.conversationId, due)
                synchronized(lock) {
                    armed[settings.conversationId] = seconds * 1000L
                    startLocked(settings.conversationId, due, seconds * 1000L)
                }
            }
        }
    }

    private fun restartLocked(id: Long) {
        jobs.remove(id)?.cancel()
        val wait = armed[id]
        if (wait == null) {
            removeCountdownLocked(id)
            saveDue(id, null)
            return
        }
        val due = AutoReplyRule.nextDueAt(true, wait / 1000, drafts[id].orEmpty(), clock())
        if (due == null) {
            removeCountdownLocked(id)
            saveDue(id, null)
            return
        }
        startLocked(id, due, wait)
        saveDue(id, due)
    }

    private fun startLocked(id: Long, due: Long, total: Long) {
        jobs.remove(id)?.cancel()
        _countdowns.update { it + (id to AutoReplyCountdown(due, total)) }
        jobs[id] = scope.launch {
            hold("auto:$id") {
                val remain = due - clock()
                if (remain > 0) delay(remain)
                onDue(id, due)
                // 多挂一小会儿，等回复那边接上保活再松手
                delay(HANDOVER_MS)
            }
        }
    }

    private fun removeCountdownLocked(id: Long) {
        _countdowns.update { it - id }
    }

    private suspend fun onDue(id: Long, due: Long) {
        val current = synchronized(lock) {
            if (_countdowns.value[id]?.dueAt != due) {
                false
            } else {
                armed.remove(id)
                jobs.remove(id)
                removeCountdownLocked(id)
                true
            }
        }
        if (!current) return
        wakeup?.cancel(id)
        // 对方还在一条条打字时先等它打完，不然我中途发的那句就没人回了
        while (isRunning(id)) delay(BUSY_CHECK_MS)
        claimAndFire(id, due)
    }

    // 系统闹钟或后台兜底任务到点时调用：把数据库里已经到点的倒计时都处理掉。
    // 软件还活着时计时器可能已经先处理了，这里靠 claimAutoReplyDue 抢，抢不到就是别人已经回复过
    suspend fun fireDue() {
        val now = clock()
        val pending = runCatching { dao.pendingAutoReplies() }.getOrDefault(emptyList())
        for (settings in pending) {
            val due = settings.autoReplyDueAt ?: continue
            if (now < due) continue
            val id = settings.conversationId
            // 正在回复的会话留给计时器，等打完再回
            if (isRunning(id)) continue
            synchronized(lock) {
                armed.remove(id)
                jobs.remove(id)?.cancel()
                removeCountdownLocked(id)
            }
            claimAndFire(id, due)
        }
    }

    private suspend fun claimAndFire(id: Long, due: Long) {
        val claimed = runCatching { dao.claimAutoReplyDue(id, due) }.getOrDefault(0) > 0
        if (!claimed) return
        val settings = runCatching { dao.settingsOf(id) }.getOrNull()
        val exists = runCatching { dao.rowById(id) != null }.getOrDefault(false)
        val fireNow = AutoReplyRule.shouldFire(
            enabled = settings?.autoReply == true,
            dueAt = due,
            now = clock(),
            replyRunning = isRunning(id),
            conversationExists = exists,
        )
        if (fireNow) fire(id)
    }

    private fun saveDue(id: Long, due: Long?) {
        if (due != null) wakeup?.schedule(id, due) else wakeup?.cancel(id)
        scope.launch { runCatching { dao.setAutoReplyDueAt(id, due) } }
    }

    private companion object {
        const val HANDOVER_MS = 3000L
        const val BUSY_CHECK_MS = 1000L
    }
}
