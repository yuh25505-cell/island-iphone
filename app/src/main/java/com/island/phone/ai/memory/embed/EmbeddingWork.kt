package com.island.phone.ai.memory.embed

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.island.phone.IslandApplication
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

// 后台向量化：WorkManager 在联网时叫醒它，跑完后如果还有任务在等重试，就排到最早的那个时间再来。
// 断网时它根本不会开跑，聊天不受影响；恢复联网后自动补
class EmbeddingWork(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as IslandApplication
        val next = try {
            app.embeddingRunner.run()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 出了意外就这样收工，任务还留在队列里，下次启动或下次有新任务时再跑
            return Result.success()
        }
        if (next != null) {
            app.embeddingScheduler.later(next - System.currentTimeMillis())
        }
        return Result.success()
    }
}

class EmbeddingScheduler(private val context: Context) {

    // 现在就跑：启动软件时、写入新记忆后叫一次。正在跑的话排在它后面，不会漏掉刚进来的任务
    fun kick() {
        enqueue(NAME_NOW, 0L, ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    // 过一会儿再跑（等重试的任务）。同时只留一个，新的排期换掉旧的
    fun later(delayMs: Long) {
        enqueue(NAME_LATER, delayMs.coerceAtLeast(MIN_GAP_MS), ExistingWorkPolicy.REPLACE)
    }

    private fun enqueue(name: String, delayMs: Long, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<EmbeddingWork>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(name, policy, request)
    }

    private companion object {
        const val NAME_NOW = "memory_embed_now"
        const val NAME_LATER = "memory_embed_later"

        // 防呆：万一有到期却没跑掉的任务，也不会立刻原地再叫醒自己
        const val MIN_GAP_MS = 60_000L
    }
}
