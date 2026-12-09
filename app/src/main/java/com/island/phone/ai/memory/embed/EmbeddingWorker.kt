package com.island.phone.ai.memory.embed

import com.island.phone.data.db.memory.MemoryAuxDao
import com.island.phone.data.db.memory.MemoryDao
import com.island.phone.data.db.memory.MemoryEmbeddingEntity
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryTaskEntity
import com.island.phone.data.db.memory.MemoryTaskStatus
import com.island.phone.data.db.memory.MemoryTaskType
import com.island.phone.net.ApiConfig
import com.island.phone.net.ApiErrorKind
import com.island.phone.net.ApiException
import com.island.phone.net.EmbeddingClient
import kotlin.coroutines.cancellation.CancellationException

// 这一次向量化用的设置，都来自「向量记忆」那个接口的配置，代码里不写默认数字。
// dimensions：要求的向量长度，0 表示不要求；maxChars：每条最多送多少字，0 表示不截断；
// batchSize：一次送几条，0 表示不分批（这时一次只送一条，最稳）
class EmbeddingSettings(
    val modelId: String,
    val version: Int,
    val dimensions: Int,
    val maxChars: Int,
    val batchSize: Int,
)

class EmbeddingRunResult(val done: Int, val retryLater: Int, val failed: Int, val skipped: Int)

interface EmbeddingApi {
    suspend fun embed(texts: List<String>): List<FloatArray>
}

interface EmbeddingStore {
    suspend fun dueTasks(now: Long, limit: Int): List<MemoryTaskEntity>
    suspend fun record(id: Long): MemoryRecordEntity?
    suspend fun saveEmbedding(embedding: MemoryEmbeddingEntity)
    suspend fun updateTask(task: MemoryTaskEntity)
    suspend fun deleteTask(id: Long)
}

// 真正的接口和数据库接上来的两个小零件
class ClientEmbeddingApi(private val client: EmbeddingClient, private val config: ApiConfig) : EmbeddingApi {
    override suspend fun embed(texts: List<String>): List<FloatArray> = client.embed(config, texts)
}

class DbEmbeddingStore(private val memory: MemoryDao, private val aux: MemoryAuxDao) : EmbeddingStore {
    override suspend fun dueTasks(now: Long, limit: Int): List<MemoryTaskEntity> =
        aux.dueTasksOfType(MemoryTaskType.EMBED, MemoryTaskStatus.PENDING, now, limit)

    override suspend fun record(id: Long): MemoryRecordEntity? = memory.recordById(id)

    override suspend fun saveEmbedding(embedding: MemoryEmbeddingEntity) {
        memory.saveEmbedding(embedding)
    }

    override suspend fun updateTask(task: MemoryTaskEntity) = aux.updateTask(task)

    override suspend fun deleteTask(id: Long) = aux.deleteTask(id)
}

// 向量化执行一轮：取到期的向量任务 → 读记忆最新正文 → 请求向量 → 核对 → 存起来。
// 几条铁规矩：请求失败或向量不合格时绝不写空向量、不写残缺向量；失败不影响别的任何功能；
// 记忆已经被删了的任务直接清掉；不自动重试的失败留在队列里（状态「失败」），等手动重试。
class EmbeddingWorker(
    private val store: EmbeddingStore,
    private val api: EmbeddingApi,
    private val settings: EmbeddingSettings,
    private val policy: EmbeddingRetryPolicy,
    private val clock: () -> Long,
) {
    suspend fun runOnce(): EmbeddingRunResult {
        val now = clock()
        val limit = if (settings.batchSize > 0) settings.batchSize else 1
        var done = 0
        var later = 0
        var failed = 0
        var skipped = 0

        val work = ArrayList<Pair<MemoryTaskEntity, String>>()
        for (task in store.dueTasks(now, limit)) {
            val memoryId = EmbeddingTasks.memoryIdOf(task.payload)
            if (memoryId == null) {
                store.updateTask(failure(task, now, ApiErrorKind.BAD_REQUEST, "任务内容看不懂", null))
                failed++
                continue
            }
            val record = store.record(memoryId)
            if (record == null) {
                store.deleteTask(task.id)
                skipped++
                continue
            }
            work.add(task to clip(record.content))
        }
        if (work.isEmpty()) return EmbeddingRunResult(done, later, failed, skipped)

        val vectors: List<FloatArray>? = try {
            api.embed(work.map { it.second })
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            for ((task, _) in work) {
                val next = failure(task, now, e.kind, e.message ?: "向量请求失败", e.retryAfterMs)
                store.updateTask(next)
                if (next.status == MemoryTaskStatus.PENDING) later++ else failed++
            }
            null
        } catch (e: Exception) {
            for ((task, _) in work) {
                val next = failure(task, now, ApiErrorKind.NETWORK, e.message ?: "向量请求失败", null)
                store.updateTask(next)
                if (next.status == MemoryTaskStatus.PENDING) later++ else failed++
            }
            null
        }
        if (vectors == null) return EmbeddingRunResult(done, later, failed, skipped)

        if (vectors.size != work.size) {
            for ((task, _) in work) {
                store.updateTask(failure(task, now, ApiErrorKind.PARSE, "返回的向量条数对不上", null))
                failed++
            }
            return EmbeddingRunResult(done, later, failed, skipped)
        }

        for ((index, pair) in work.withIndex()) {
            val task = pair.first
            val vector = vectors[index]
            val wrongLength = settings.dimensions > 0 && vector.size != settings.dimensions
            if (!VectorCodec.isUsable(vector) || wrongLength) {
                store.updateTask(failure(task, now, ApiErrorKind.PARSE, "返回的向量不能用", null))
                failed++
                continue
            }
            val memoryId = EmbeddingTasks.memoryIdOf(task.payload) ?: continue
            store.saveEmbedding(
                MemoryEmbeddingEntity(
                    memoryId = memoryId,
                    modelId = settings.modelId,
                    dimension = vector.size,
                    version = settings.version,
                    vector = VectorCodec.encode(vector),
                    createdAt = now,
                    stale = false,
                ),
            )
            store.updateTask(task.copy(status = MemoryTaskStatus.DONE, errorReason = null, updatedAt = now))
            done++
        }
        return EmbeddingRunResult(done, later, failed, skipped)
    }

    private fun clip(text: String): String =
        if (settings.maxChars > 0 && text.length > settings.maxChars) text.take(settings.maxChars) else text

    // 失败后任务怎么办：能重试又有间隔设置的，改成「等重试」并排好下次时间；否则标「失败」留着
    private fun failure(
        task: MemoryTaskEntity,
        now: Long,
        kind: ApiErrorKind,
        reason: String,
        retryAfterMs: Long?,
    ): MemoryTaskEntity {
        val attempt = task.retryCount + 1
        val delay = if (kind.retryable) policy.delayAfter(attempt, retryAfterMs) else null
        return if (delay != null) {
            task.copy(
                status = MemoryTaskStatus.PENDING,
                retryCount = attempt,
                nextRetryAt = now + delay,
                errorReason = reason,
                updatedAt = now,
            )
        } else {
            task.copy(
                status = MemoryTaskStatus.FAILED,
                retryCount = attempt,
                nextRetryAt = 0L,
                errorReason = reason,
                updatedAt = now,
            )
        }
    }
}
