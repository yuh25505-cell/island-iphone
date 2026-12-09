package com.island.phone.app.yunian.memory

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.island.phone.ai.memory.embed.EmbeddingMigration
import com.island.phone.ai.memory.embed.EmbeddingTasks
import com.island.phone.ai.memory.embed.MigrationProgress
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemoryTaskStatus
import com.island.phone.data.db.memory.MemoryTaskType
import com.island.phone.data.settings.ApiKind
import com.island.phone.data.settings.ApiStore
import com.island.phone.data.settings.EmbeddingPrefsStore
import com.island.phone.data.settings.YunianPrefsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt

// 失败队列里的一行：哪条记忆、为什么失败
class VectorFailure(val taskId: Long, val text: String, val reason: String)

// 三张统计：已生成、待生成、失败
class VectorStats(val built: Int, val waiting: Int, val failed: Int)

// 失败后自动重试的三个数字，用户自己填，空就是没设置
class VectorRetryNumbers(val baseMinutes: Int?, val maxMinutes: Int?, val maxTries: Int?)

// 屿年向量页的状态（P8-3）。只展示状态、调用 P6-5 和 P7-4 已经做好的功能，不另写向量逻辑。
// 统计、失败队列都只看「这个角色」的，按角色重建不影响别的角色
class MemoryVectorState(
    private val db: IslandDatabase,
    private val yunian: YunianPrefsStore,
    private val prefs: EmbeddingPrefsStore,
    private val apiStore: ApiStore,
    private val migrator: EmbeddingMigration,
    private val wake: () -> Unit,
    private val scope: CoroutineScope,
) {
    var loaded by mutableStateOf(false)
        private set
    var roles by mutableStateOf<List<CharacterEntity>>(emptyList())
        private set
    var selectedId by mutableStateOf<Long?>(null)
        private set
    var modelName by mutableStateOf("")
        private set
    var dimensions by mutableStateOf(0)
        private set
    var stats by mutableStateOf(VectorStats(0, 0, 0))
        private set
    var failures by mutableStateOf<List<VectorFailure>>(emptyList())
        private set
    var retry by mutableStateOf(VectorRetryNumbers(null, null, null))
        private set
    var progress by mutableStateOf<MigrationProgress?>(null)
        private set
    var message by mutableStateOf<String?>(null)

    val roleName: String
        get() = roles.firstOrNull { it.id == selectedId }?.name.orEmpty()

    private var generation = 0

    fun start() {
        act {
            val list = db.characterDao().allRoles()
            roles = list
            val remembered = yunian.lastCharacter()
            selectedId = list.firstOrNull { it.id == remembered }?.id ?: list.firstOrNull()?.id
            load()
            loaded = true
        }
    }

    fun selectRole(id: Long) {
        if (id == selectedId) return
        selectedId = id
        act {
            yunian.setLastCharacter(id)
            load()
        }
    }

    // 失败的单条重试：任务改回等待、次数清零、马上叫醒后台向量化
    fun retryOne(taskId: Long) {
        act {
            resetFailed(taskId, System.currentTimeMillis())
            wake()
            message = "已重新排队"
            load()
        }
    }

    // 这个角色失败的全部重试
    fun retryAll() {
        act {
            val now = System.currentTimeMillis()
            val list = failures
            list.forEach { resetFailed(it.taskId, now) }
            wake()
            message = if (list.isEmpty()) "没有失败的" else "已重新排队 ${list.size} 条"
            load()
        }
    }

    // 全部重建：把这个角色（或全部角色）的旧向量标成过期，再把每条记忆排进向量队列。
    // 按角色重建只动这个角色名下的记忆，别的角色一条不动
    fun rebuild(all: Boolean) {
        act {
            if (progress != null) {
                message = "正在换模型，先完成或取消"
                return@act
            }
            val config = apiStore.configFor(ApiKind.VECTOR)
            if (config == null || config.baseUrl.isBlank() || config.model.isBlank()) {
                message = "先把向量记忆的接口填好"
                return@act
            }
            val owner = selectedId
            if (!all && owner == null) return@act
            val aux = db.memoryAuxDao()
            val now = System.currentTimeMillis()
            val oldFailures = if (all || owner == null) emptyList() else loadFailures(owner)
            if (all) {
                aux.deleteTasksOfType(
                    MemoryTaskType.EMBED,
                    listOf(MemoryTaskStatus.PENDING, MemoryTaskStatus.FAILED),
                )
                aux.markAllVectorsStale()
            } else if (owner != null) {
                aux.markOwnerVectorsStale(MemoryOwnerScope.CHARACTER, owner)
            }
            var after = 0L
            var queued = 0
            while (true) {
                val ids = if (all || owner == null) {
                    aux.aliveIds(MemoryStatus.DELETED, after, PAGE)
                } else {
                    aux.aliveIdsOfOwner(MemoryOwnerScope.CHARACTER, owner, MemoryStatus.DELETED, after, PAGE)
                }
                if (ids.isEmpty()) break
                ids.forEach { EmbeddingTasks.enqueue(aux, it, now) }
                queued += ids.size
                after = ids.last()
                if (ids.size < PAGE) break
            }
            // 这个角色原来失败的任务已经被新任务取代，留着会重复
            oldFailures.forEach { aux.deleteTask(it.taskId) }
            wake()
            message = if (queued == 0) "没有可重建的记忆" else "已排队 $queued 条"
            load()
        }
    }

    // 存失败自动重试的三个数字，传空就是清掉这一项
    fun saveRetry(baseMinutes: Int?, maxMinutes: Int?, maxTries: Int?) {
        act {
            prefs.set(baseMinutes, maxMinutes, maxTries)
            message = "已保存"
            load()
        }
    }

    // 换模型：把所有记忆用「向量记忆」接口里现在填的模型重新建向量
    fun startMigration() {
        act {
            val config = apiStore.configFor(ApiKind.VECTOR)
            if (config == null || config.baseUrl.isBlank() || config.model.isBlank()) {
                message = "先把向量记忆的接口填好"
                return@act
            }
            val result = migrator.start(config.model)
            message = if (result.ok && result.queued > 0) {
                "${result.message}，共 ${result.queued} 条"
            } else {
                result.message
            }
            load()
        }
    }

    fun pauseMigration() {
        act {
            migrator.pause()
            load()
        }
    }

    fun resumeMigration() {
        act {
            migrator.resume()
            load()
        }
    }

    fun cancelMigration() {
        act {
            migrator.cancel()
            message = "已取消，继续用旧模型"
            load()
        }
    }

    // 抽样对比：抽几条、看前几名，都由用户自己填
    fun sample(size: Int, top: Int) {
        act {
            val result = migrator.sample(size, top)
            val overlap = result?.averageOverlap
            message = when {
                result == null -> "没有在重建"
                overlap == null -> "没有可比的向量"
                else -> "重合 ${(overlap * 100).roundToInt()}%，抽 ${result.sampled} 条，可比 ${result.compared} 条"
            }
        }
    }

    // 确认切换：只有建完了才能切，切了才清旧模型的向量
    fun confirmSwitch() {
        act {
            message = if (migrator.confirmSwitch()) "已切换" else "还没建完，不能切换"
            load()
        }
    }

    fun reload() {
        act { load() }
    }

    private suspend fun resetFailed(taskId: Long, now: Long) {
        val aux = db.memoryAuxDao()
        val task = aux.taskById(taskId) ?: return
        aux.updateTask(
            task.copy(
                status = MemoryTaskStatus.PENDING,
                retryCount = 0,
                nextRetryAt = 0L,
                errorReason = null,
                updatedAt = now,
            ),
        )
    }

    private suspend fun load() {
        val gen = ++generation
        val config = apiStore.configFor(ApiKind.VECTOR)
        val model = config?.model.orEmpty()
        val dim = config?.dimensions ?: 0
        val policy = prefs.policy()
        val mig = migrator.progress()
        val owner = selectedId
        var newStats = VectorStats(0, 0, 0)
        var newFailures: List<VectorFailure> = emptyList()
        if (owner != null) {
            val aux = db.memoryAuxDao()
            val alive = aux.countAliveOfOwner(MemoryOwnerScope.CHARACTER, owner, MemoryStatus.DELETED)
            val built = if (model.isBlank()) {
                0
            } else {
                aux.countWithVectorOfOwner(MemoryOwnerScope.CHARACTER, owner, MemoryStatus.DELETED, model)
            }
            newFailures = loadFailures(owner)
            val waiting = (alive - built - newFailures.size).coerceAtLeast(0)
            newStats = VectorStats(built, waiting, newFailures.size)
        }
        if (gen != generation) return
        modelName = model
        dimensions = dim
        retry = VectorRetryNumbers(
            baseMinutes = policy.baseDelayMs?.let { (it / MINUTE_MS).toInt() },
            maxMinutes = policy.maxDelayMs?.let { (it / MINUTE_MS).toInt() },
            maxTries = policy.maxTries,
        )
        progress = mig
        stats = newStats
        failures = newFailures
    }

    // 失败的向量任务里，属于这个角色的那些：先取失败任务，再查对应的记忆是不是这个角色的
    private suspend fun loadFailures(owner: Long): List<VectorFailure> {
        val aux = db.memoryAuxDao()
        val tasks = aux.tasksOfTypeAndStatus(MemoryTaskType.EMBED, MemoryTaskStatus.FAILED, FAILURE_LIMIT)
        val pairs = tasks.mapNotNull { task ->
            EmbeddingTasks.memoryIdOf(task.payload)?.let { task to it }
        }
        if (pairs.isEmpty()) return emptyList()
        val records = HashMap<Long, MemoryRecordEntity>()
        pairs.map { it.second }.distinct().chunked(CHUNK).forEach { chunk ->
            db.memoryDao().recordsByIds(chunk).forEach { records[it.id] = it }
        }
        return pairs.mapNotNull { (task, memoryId) ->
            val record = records[memoryId] ?: return@mapNotNull null
            if (record.ownerScope != MemoryOwnerScope.CHARACTER || record.ownerId != owner) return@mapNotNull null
            VectorFailure(task.id, record.summary.ifBlank { record.content }, task.errorReason.orEmpty())
        }
    }

    private fun act(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "没有完成"
            }
        }
    }

    private companion object {
        const val PAGE = 500
        const val CHUNK = 400
        const val FAILURE_LIMIT = 1000
        const val MINUTE_MS = 60_000L
    }
}
