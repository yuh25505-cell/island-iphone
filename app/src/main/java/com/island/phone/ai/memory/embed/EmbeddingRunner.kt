package com.island.phone.ai.memory.embed

import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.memory.MemoryTaskStatus
import com.island.phone.data.db.memory.MemoryTaskType
import com.island.phone.data.settings.ApiKind
import com.island.phone.data.settings.ApiStore
import com.island.phone.data.settings.EmbeddingPrefsStore
import com.island.phone.net.EmbeddingClient

// 向量记录里存的「版本」。换向量模型的流程（P7-4）按模型名区分新旧向量
const val EMBED_VERSION = 1

// 后台跑一次向量化：读「向量记忆」接口配置 → 把到期的任务连着跑完。
// 接口没配好就什么都不做，任务原样留着，等配好之后下一次再跑。
// 换模型重建期间（P7-4）：暂停了就不跑；接口里的模型和要换成的模型对不上也不跑，免得把向量建到别的模型名下。
// 返回下一次最早该再来的时间（有任务在等重试时），没有就是空
class EmbeddingRunner(
    private val db: IslandDatabase,
    private val apiStore: ApiStore,
    private val prefs: EmbeddingPrefsStore,
    private val client: EmbeddingClient = EmbeddingClient(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    suspend fun run(): Long? {
        val config = apiStore.configFor(ApiKind.VECTOR) ?: return null
        if (config.baseUrl.isBlank() || config.model.isBlank()) return null
        val migrating = prefs.migrationState()
        if (migrating != null && (migrating.paused || migrating.targetModelId != config.model)) return null
        val settings = EmbeddingSettings(
            modelId = config.model,
            version = EMBED_VERSION,
            dimensions = config.dimensions,
            maxChars = config.maxChars,
            batchSize = config.batchSize,
        )
        val aux = db.memoryAuxDao()
        val worker = EmbeddingWorker(
            store = DbEmbeddingStore(db.memoryDao(), aux),
            api = ClientEmbeddingApi(client, config),
            settings = settings,
            policy = prefs.policy(),
            clock = clock,
        )
        EmbeddingDrain.drain { worker.runOnce() }
        return aux.earliestRetryOfType(MemoryTaskType.EMBED, MemoryTaskStatus.PENDING)
    }
}
