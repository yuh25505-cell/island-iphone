package com.island.phone.ai.context.modules

import com.island.phone.ai.context.ContextBlock
import com.island.phone.ai.context.ContextBlockKind
import com.island.phone.ai.context.ContextReadRequest
import com.island.phone.ai.context.RecallItem
import com.island.phone.ai.context.RecallReceipt
import com.island.phone.ai.context.SettingsOwner
import com.island.phone.ai.context.SkipReason
import com.island.phone.ai.memory.retrieve.HybridRecall
import com.island.phone.ai.memory.retrieve.MemoryPostProcess
import com.island.phone.ai.memory.retrieve.MemoryReadScope
import com.island.phone.ai.memory.retrieve.MemoryReranker
import com.island.phone.ai.memory.retrieve.PostContext
import com.island.phone.ai.memory.retrieve.PostLimits
import com.island.phone.ai.memory.retrieve.QueryEmbedder
import com.island.phone.ai.memory.retrieve.QueryVector
import com.island.phone.ai.memory.retrieve.RecallLimits
import com.island.phone.ai.memory.retrieve.RecallQuery
import com.island.phone.ai.memory.retrieve.RecallReceiptWriter
import com.island.phone.ai.memory.retrieve.RecallStore
import com.island.phone.data.db.memory.MemoryRecordEntity
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException

// 记忆深度这几个数字：全部由用户自己在设置里填，代码里没有默认数字。
// topK 每次最多注入几条；vectorBatch 向量一批读几条；keywordCandidates 关键词最多看几条；
// expandLimit 沿关联多带几条（0 就不带）；diversityHead 看前几条是不是太单一（0 或 1 就不管）
class MemoryRecallConfig(
    val topK: Int,
    val vectorBatch: Int,
    val keywordCandidates: Int,
    val expandLimit: Int,
    val diversityHead: Int,
)

// 这些数字按角色或群聊各自保存。没填返回空，对应的记忆块就不读。
// 屿年里的记忆设置（P8-7）做好后，换掉 NoMemoryRecallSettings 即可
interface MemoryRecallSettings {
    suspend fun config(owner: SettingsOwner): MemoryRecallConfig?
}

object NoMemoryRecallSettings : MemoryRecallSettings {
    override suspend fun config(owner: SettingsOwner): MemoryRecallConfig? = null
}

// 检索词变成向量。拆成接口是为了电脑上能用假的测
fun interface QueryVectorSource {
    suspend fun vectorOf(text: String): QueryVector?
}

// 向量记忆读取（P7-6）：权限过滤 → 混合召回 → 重排 → 后处理 → 写回执 → 拼成一块文字。
// 检索词由请求里的 memoryQuery 给；没给、没填记忆深度、没有设置的主人，都是写明原因的跳过块。
// 向量没配好时自动只靠关键词；重排没配时用本地融合排序；这些都不影响聊天
class VectorMemoryModule(
    private val recall: HybridRecall,
    private val post: MemoryPostProcess,
    private val reranker: MemoryReranker,
    private val store: RecallStore,
    private val vectors: QueryVectorSource,
    private val settings: MemoryRecallSettings = NoMemoryRecallSettings,
    private val receipts: RecallReceiptWriter? = null,
) : ContextModule {
    override val kind = ContextBlockKind.VECTOR_MEMORY

    override suspend fun read(request: ContextReadRequest, env: ContextEnv): List<ContextBlock> {
        val owner = request.settingsOwner
            ?: return listOf(skip(env, "没有设置的主人"))
        val config = settings.config(owner)
        if (config == null || config.topK <= 0) {
            return listOf(skip(env, "记忆深度没设置，不读记忆"))
        }
        val queryText = request.memoryQuery.trim()
        if (queryText.isEmpty()) return listOf(skip(env, "这一轮没有检索词"))

        val scope = MemoryReadScope.of(request)
        val query = RecallQuery(queryText)
        val queryVector = vectors.vectorOf(queryText)

        val outcome = recall.recall(
            scope = scope,
            query = query,
            queryVector = queryVector,
            limits = RecallLimits(config.topK, config.vectorBatch, config.keywordCandidates),
        )
        if (outcome.candidates.isEmpty()) return listOf(skip(env, "没有找到相关记忆"))

        val reranked = reranker.rerank(query, outcome.candidates)
        val resolution = store.resolve(scope)
        val readable = store.readableIds(scope, resolution)
        val result = post.process(
            candidates = reranked.candidates,
            ctx = PostContext(now = env.now, askingPast = false, readable = readable),
            limits = PostLimits(config.topK, config.expandLimit, config.diversityHead),
        )

        // 回执写失败不影响这一轮的回复；回执里带上这一轮的查询词和场景，检索调试页要显示
        try {
            receipts?.write(request.requestId, env.now, result, queryText, request.sceneId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 忽略
        }

        val receipt = RecallReceipt(
            requestId = request.requestId,
            items = result.injected.map {
                RecallItem(it.record.id, it.rank, it.score, true, it.reasons.joinToString("；"))
            } + result.dropped.mapIndexed { index, d ->
                RecallItem(d.record.id, result.injected.size + index + 1, d.score, false, d.reason)
            },
            createdAt = env.now,
        )
        if (result.injected.isEmpty()) return listOf(skip(env, "找到的记忆都被挡下了"))

        val text = result.injected.joinToString("\n") { line(it.record, it.marker) }
        return listOf(
            ContextBlock.of(
                kind = kind,
                text = text,
                source = SOURCE,
                readAt = env.now,
                ownerCharacterId = request.characterId,
                receipt = receipt,
            ),
        )
    }

    private fun skip(env: ContextEnv, detail: String): ContextBlock =
        ContextBlock.skipped(kind, SkipReason.EMPTY, detail, SOURCE, env.now)

    // 一条记忆一行：「（标记）日期　正文」
    private fun line(r: MemoryRecordEntity, marker: String?): String {
        val sb = StringBuilder("- ")
        if (marker != null) sb.append('（').append(marker).append('）')
        val day = dayText(r)
        if (day != null) sb.append(day).append('　')
        sb.append(r.content.trim())
        return sb.toString()
    }

    private fun dayText(r: MemoryRecordEntity): String? {
        val t = r.eventTimeStart ?: return null
        val zone = try {
            ZoneId.of(r.timezone)
        } catch (e: Exception) {
            ZoneId.of("UTC")
        }
        return Instant.ofEpochMilli(t).atZone(zone).toLocalDate().toString()
    }

    companion object {
        const val SOURCE = "vector_memory"

        fun queryVectorSource(embedder: QueryEmbedder): QueryVectorSource =
            QueryVectorSource { text -> embedder.embed(text) }
    }
}
