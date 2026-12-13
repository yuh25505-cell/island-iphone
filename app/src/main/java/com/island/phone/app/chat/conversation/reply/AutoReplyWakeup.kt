package com.island.phone.app.chat.conversation.reply

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.island.phone.IslandApplication
import com.island.phone.service.ReplyNotifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

// 自动回复到点后「叫醒软件」的办法。软件被系统杀掉、手机锁屏时，协程计时器不会走，靠它叫醒
interface AutoReplyWakeup {
    fun schedule(conversationId: Long, dueAt: Long)
    fun cancel(conversationId: Long)
}

// P9-1c：系统闹钟 + 后台兜底任务，两路同时挂，谁先到谁去回复，后到的发现已经回复过就直接退出。
// 有「精确闹钟」权限就用精确闹钟，没有就用允许在休眠中执行的普通闹钟（可能晚几分钟）
class SystemAutoReplyWakeup(private val context: Context) : AutoReplyWakeup {

    @SuppressLint("ScheduleExactAlarm")
    override fun schedule(conversationId: Long, dueAt: Long) {
        runCatching {
            val alarms = context.getSystemService(AlarmManager::class.java)
            val intent = alarmIntent(conversationId)
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()
            try {
                if (canExact) {
                    alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, dueAt, intent)
                } else {
                    alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, dueAt, intent)
                }
            } catch (e: SecurityException) {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, dueAt, intent)
            }
        }
        runCatching {
            val delay = (dueAt - System.currentTimeMillis()).coerceAtLeast(0L)
            val request = OneTimeWorkRequestBuilder<AutoReplyWork>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(workName(conversationId), ExistingWorkPolicy.REPLACE, request)
        }
    }

    override fun cancel(conversationId: Long) {
        runCatching { context.getSystemService(AlarmManager::class.java).cancel(alarmIntent(conversationId)) }
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(workName(conversationId)) }
    }

    private fun alarmIntent(conversationId: Long): PendingIntent {
        val intent = Intent(context, AutoReplyAlarmReceiver::class.java).setAction(ACTION)
        return PendingIntent.getBroadcast(
            context,
            conversationId.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun workName(conversationId: Long) = "chat_auto_reply_$conversationId"

    private companion object {
        const val ACTION = "com.island.phone.AUTO_REPLY_DUE"
    }
}

// 系统闹钟响了：把所有到点的自动回复检查一遍
class AutoReplyAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as IslandApplication
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.autoReplyScheduler.fireDue()
                // 闹钟这边很快就结束了，另开一个后台任务守着，直到回复写完
                waitForReplies(app)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 这次没成功，后台兜底任务和下次打开软件时还会再查
            } finally {
                pending.finish()
            }
        }
    }

    private fun waitForReplies(context: Context) {
        val request = OneTimeWorkRequestBuilder<AutoReplyWork>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("chat_reply_wait", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }
}

// 后台兜底任务：系统闹钟没响（被省电策略拦了）时，靠它到点叫醒；并且一直守到回复写完，中途不让系统冻住软件
class AutoReplyWork(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as IslandApplication
        try {
            app.autoReplyScheduler.fireDue()
            delay(3000)
            app.chatReplyEngine.running.first { it.isEmpty() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 收工，任务留在数据库里，下次打开软件会接上
        }
        return Result.success()
    }

    // 安卓 12 以下执行加急任务时系统会要一条常驻通知
    override suspend fun getForegroundInfo(): ForegroundInfo {
        ReplyNotifier.ensureChannels(applicationContext)
        return ForegroundInfo(1003, ReplyNotifier.buildRunning(applicationContext))
    }
}
