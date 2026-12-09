package com.island.phone.ai.memory.embed

import com.island.phone.ai.memory.retrieve.TopK
import com.island.phone.ai.memory.retrieve.VectorMath
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.memory.MemoryEmbeddingEntity
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemoryTaskStatus
import com.island.phone.data.db.memory.MemoryTaskType

// 一次换向量模型的重建记录：要换成哪个模型、什么时候开始的、现在是不是暂停
class MigrationState(val targetModelId: String, val startedAt: Long, val paused: Boolean)

interface MigrationStateStore {
    suspend fun migrationState(): MigrationState?
    suspend fun saveMigrationState(state: MigrationState?)
}

// 重建要用到的数据存取，拆成接口是为了电脑上能用假数据直接测
interface MigrationStore {
    suspend fun aliveCount(): Int
    suspend fun freshCount(modelId: String): Int
    suspend fun idsWithoutVector(modelId: String, afterId: Long, limit: Int): List<Long>
    suspend fun enqueue(memoryId: Long, now: Long)
    suspend fun pendingTaskCount(): Int
    suspend fun failedTaskCount(): Int
    suspend fun deleteEmbeddingTasks()
    suspend fun deleteVectorsOfModel(modelId: String)
    suspend fun deleteVectorsExcept(modelId: String)
    suspend fun sampleIds(modelId: String, limit: Int): List<Long>
    suspend fun embeddingsOf(memoryId: Long): List<MemoryEmbeddingEntity>
    suspend fun embeddingBatch(modelId: String, afterId: Long, limit: Int): List<MemoryEmbeddingEntity>
}

class DbMigrationStore(private val db: IslandDatabase) : MigrationStore {
    private val aux get() = db.memoryAuxDao()
    private val memory get() = db.memoryDao()

    override suspend fun aliveCount(): Int = aux.countAliveRecords(MemoryStatus.DELETED)
    override suspend fun freshCount(modelId: String): Int = aux.countFreshVectors(modelId)
    override suspend fun idsWithoutVector(modelId: String, afterId: Long, limit: Int): List<Long> =
        aux.recordIdsWithoutVector(modelId, MemoryStatus.DELETED, afterId, limit)

    override suspend fun enqueue(memoryId: Long, now: Long) {
        EmbeddingTasks.enqueue(aux, memoryId, now)
    }

    override suspend fun pendingTaskCount(): Int = aux.countTasksOfType(MemoryTaskType.EMBED, MemoryTaskStatus.PENDING)
    override suspend fun failedTaskCount(): Int = aux.countTasksOfType(MemoryTaskType.EMBED, MemoryTaskStatus.FAILED)
    override suspend fun deleteEmbeddingTasks() {
        aux.deleteTasksOfType(MemoryTaskType.EMBED, listOf(MemoryTaskStatus.PENDING, MemoryTaskStatus.FAILED))
    }

    override suspend fun deleteVectorsOfModel(modelId: String) = aux.deleteVectorsOfModel(modelId)
    override suspend fun deleteVectorsExcept(modelId: String) = aux.deleteVectorsExceptModel(modelId)
    override suspend fun sampleIds(modelId: String, limit: Int): List<Long> = aux.sampleVectorMemoryIds(modelId, limit)
    override suspend fun embeddingsOf(memoryId: Long): List<MemoryEmbeddingEntity> = memory.embeddingsOf(memoryId)
    override suspend fun embeddingBatch(modelId: String, afterId: Long, limit: Int): List<MemoryEmbeddingEntity> =
        memory.embeddingBatch(modelId, afterId, limit)
}

class MigrationStart(val ok: Boolean, val message: String, val queued: Int)

class MigrationProgress(
    val targetModelId: String,
    val total: Int,
    val built: Int,
    val waiting: Int,
    val failed: Int,
    val paused: Boolean,
) {
    val finished: Boolean get() = built >= total && waiting == 0
}

// 抽样对比：抽几条记忆，看「旧模型认为最相近的几条」和「新模型认为最相近的几条」重合多少。
// averageOverlap 是 0 到 1，没有可比的（比如原来就没有旧向量）就是空
class MigrationSample(val sampled: Int, val compared: Int, val averageOverlap: Double?)

// 换向量模型（P7-4）：新模型的向量分批重建，重建期间旧向量一条不动（每个模型的向量分开存、分开算，绝不混着比）；
// 重建完、抽样对比、你确认之后，才清理旧向量。中途取消就清掉这次建的新向量，旧的还在。
// 要换的模型必须已经是「向量记忆」接口里填的那个，后台向量化按接口里的模型建。
class EmbeddingMigration(
    private val store: MigrationStore,
    private val state: MigrationStateStore,
    private val clock: () -> Long,
    private val wake: () -> Unit = {},
) {

    // 开始重建。中途被打断后再点一次（同一个模型）就是接着建
    suspend fun start(targetModelId: String): MigrationStart {
        if (targetModelId.isBlank()) return MigrationStart(false, "没有选新的模型", 0)
        val current = state.migrationState()
        if (current != null && current.targetModelId != targetModelId) {
            return MigrationStart(false, "已经有一次重建在进行，先完成或取消它", 0)
        }
        val total = store.aliveCount()
        if (total == 0) return MigrationStart(true, "还没有记忆，不用重建", 0)
        if (current == null && store.freshCount(targetModelId) >= total) {
            return MigrationStart(true, "这个模型的向量已经是全的，不用重建", 0)
        }
        val now = clock()
        state.saveMigrationState(MigrationState(targetModelId, current?.startedAt ?: now, paused = false))
        store.deleteEmbeddingTasks()
        var after = 0L
        var queued = 0
        while (true) {
            val ids = store.idsWithoutVector(targetModelId, after, PAGE)
            if (ids.isEmpty()) break
            for (id in ids) {
                store.enqueue(id, now)
                queued++
            }
            after = ids.last()
            if (ids.size < PAGE) break
        }
        wake()
        return MigrationStart(true, "已开始重建", queued)
    }

    suspend fun progress(): MigrationProgress? {
        val st = state.migrationState() ?: return null
        return MigrationProgress(
            targetModelId = st.targetModelId,
            total = store.aliveCount(),
            built = store.freshCount(st.targetModelId),
            waiting = store.pendingTaskCount(),
            failed = store.failedTaskCount(),
            paused = st.paused,
        )
    }

    suspend fun pause() {
        val st = state.migrationState() ?: return
        state.saveMigrationState(MigrationState(st.targetModelId, st.startedAt, paused = true))
    }

    suspend fun resume() {
        val st = state.migrationState() ?: return
        state.saveMigrationState(MigrationState(st.targetModelId, st.startedAt, paused = false))
        wake()
    }

    // 取消：清掉排着的任务和这次建的新向量，旧向量一条没动，继续用旧模型
    suspend fun cancel() {
        val st = state.migrationState() ?: return
        store.deleteEmbeddingTasks()
        store.deleteVectorsOfModel(st.targetModelId)
        state.saveMigrationState(null)
    }

    suspend fun sample(sampleSize: Int, topK: Int): MigrationSample? {
        val st = state.migrationState() ?: return null
        if (sampleSize <= 0 || topK <= 0) return MigrationSample(0, 0, null)
        val ids = store.sampleIds(st.targetModelId, sampleSize)
        var compared = 0
        var sum = 0.0
        for (id in ids) {
            val all = store.embeddingsOf(id).filter { !it.stale }
            val fresh = all.firstOrNull { it.modelId == st.targetModelId } ?: continue
            val old = all.filter { it.modelId != st.targetModelId }.maxByOrNull { it.createdAt } ?: continue
            val before = neighbors(old.modelId, VectorCodec.decode(old.vector), id, topK)
            val after = neighbors(st.targetModelId, VectorCodec.decode(fresh.vector), id, topK)
            if (before.isEmpty() || after.isEmpty()) continue
            sum += before.intersect(after).size.toDouble() / minOf(before.size, after.size)
            compared++
        }
        return MigrationSample(ids.size, compared, if (compared > 0) sum / compared else null)
    }

    // 确认切换：只有重建完了才能确认，确认后才清理旧模型的向量
    suspend fun confirmSwitch(): Boolean {
        val st = state.migrationState() ?: return false
        val p = progress() ?: return false
        if (!p.finished) return false
        store.deleteVectorsExcept(st.targetModelId)
        state.saveMigrationState(null)
        return true
    }

    private suspend fun neighbors(modelId: String, query: FloatArray, selfId: Long, topK: Int): Set<Long> {
        val top = TopK(topK)
        var afterId = 0L
        while (true) {
            val batch = store.embeddingBatch(modelId, afterId, PAGE)
            if (batch.isEmpty()) break
            for (e in batch) {
                if (e.memoryId == selfId) continue
                val v = VectorCodec.decode(e.vector)
                if (v.size != query.size) continue
                top.offer(e.memoryId, VectorMath.cosine(query, v))
            }
            afterId = batch.last().id
            if (batch.size < PAGE) break
        }
        return top.sortedDescending().map { it.id }.toSet()
    }

    companion object {
        // 分页读数据库用的内部页大小，不是给用户填的设置
        private const val PAGE = 500
    }
}
