package com.island.phone.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.island.phone.IslandApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

// 回复期间多挂一个系统认可的「加急后台任务」，一直守到所有回复都写完。
// 前台服务和静音保活之外再加这一层：有些手机切到别的软件后，仍会把岛屿机的计算冻住，
// 一条条打字弹出的消息就停在半路，要回到软件才继续。加急任务是系统自己排的，不会被这样冻住
class ReplyHoldWork(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as IslandApplication
        try {
            // 给回复那边一点时间登记，别刚起来就以为没有回复在跑
            delay(START_WAIT_MS)
            app.replyTaskManager.activeCount.first { it == 0 }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 守不住也不影响回复本身
        }
        return Result.success()
    }

    // 安卓 12 以下执行加急任务时系统会要一条常驻通知
    override suspend fun getForegroundInfo(): ForegroundInfo {
        ReplyNotifier.ensureChannels(applicationContext)
        return ForegroundInfo(NOTIFICATION_ID, ReplyNotifier.buildRunning(applicationContext))
    }

    companion object {
        private const val WORK_NAME = "chat_reply_hold"
        private const val NOTIFICATION_ID = 1004
        private const val START_WAIT_MS = 1500L

        // 每次有回复开始跑就调一次；已经有一个在守着时，接在后面，不会重复叠加
        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<ReplyHoldWork>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}
