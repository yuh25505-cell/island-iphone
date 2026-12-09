package com.island.phone.ai.memory.retrieve

import com.island.phone.ai.memory.embed.VectorCodec
import com.island.phone.ai.memory.merge.MemoryListCodec
import com.island.phone.core.text.CjkBigramTokenizer
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.memory.MemoryEmbeddingEntity
import com.island.phone.data.db.memory.MemoryRecordEntity

// 混合召回要用到的数据来源，拆成接口是为了电脑上能用假数据直接测
interface RecallStore {
    suspend fun resolve(scope: MemoryReadScope): ScopeResolution
    suspend fun readableIds(scope: MemoryReadScope, resolution: ScopeResolution): Set<Long>
    suspend fun embeddingBatch(modelId: String, afterId: Long, limit: Int): List<MemoryEmbeddingEntity>
    suspend fun keywordIds(matchQuery: String): List<Long>
    suspend fun record(id: Long): MemoryRecordEntity?
}

class DbRecallStore(
    private val db: IslandDatabase,
    private val filter: MemoryScopeFilter,
) : RecallStore {
    override suspend fun resolve(scope: MemoryReadScope): ScopeResolution = filter.resolve(scope)

    override suspend fun readableIds(scope: MemoryReadScope, resolution: ScopeResolution): Set<Long> =
        filter.readableIds(scope, resolution)

    override suspend fun embeddingBatch(modelId: String, afterId: Long, limit: Int): List<MemoryEmbeddingEntity> =
        db.memoryDao().embeddingBatch(modelId, afterId, limit)

    // 全文索引里没有按角色分开，先全取出来，再用「能读的编号」筛，所以这里不设上限
    override suspend fun keywordIds(matchQuery: String): List<Long> =
        db.memoryDao().searchIds(matchQuery, Int.MAX_VALUE)

    override suspend fun record(id: Long): MemoryRecordEntity? = db.memoryDao().recordById(id)
}

// 混合召回（P7-2）：向量相似度加关键词，合并出候选。
// 先算出能读哪些记忆（权限过滤，P7-1），向量和关键词都只在能读的里面找；
// 向量一批一批读、每批算完只留前几名，不整库载入内存；过期的向量不参与；
// 向量没配好或没算出来时只靠关键词，聊天不受影响。
// 两路结果用「名次倒数」合并（名次靠前的一路给分更高，两路都找到的排最前），再按人物、主题加一点权
class HybridRecall(private val store: RecallStore) {

    suspend fun recall(
        scope: MemoryReadScope,
        query: RecallQuery,
        queryVector: QueryVector?,
        limits: RecallLimits,
        hints: RecallHints = RecallHints(),
    ): RecallOutcome {
        val resolution = store.resolve(scope)
        val readable = store.readableIds(scope, resolution)
        if (readable.isEmpty() || limits.topK <= 0) return RecallOutcome(emptyList(), readable.size, false, false)

        val vectorHits = if (queryVector != null) scanVectors(readable, queryVector, limits) else emptyList()
        val keywordHits = keywordRank(readable, query, limits)

        val acc = LinkedHashMap<Long, Acc>()
        vectorHits.forEachIndexed { index, hit ->
            val a = acc.getOrPut(hit.id) { Acc() }
            a.vectorScore = hit.score
            a.vectorRank = index + 1
        }
        keywordHits.forEachIndexed { index, hit ->
            val a = acc.getOrPut(hit.id) { Acc() }
            a.keywordScore = hit.score
            a.keywordRank = index + 1
        }

        val out = ArrayList<RecallCandidate>()
        for ((id, a) in acc) {
            val record = store.record(id) ?: continue
            if (!inTimeWindow(record, hints)) continue
            val reasons = ArrayList<String>()
            var score = 0.0
            if (a.vectorRank > 0) {
                score += 1.0 / (RRF_K + a.vectorRank)
                reasons.add("向量相似度 " + "%.3f".format(a.vectorScore ?: 0.0) + "，第 " + a.vectorRank + " 名")
            }
            if (a.keywordRank > 0) {
                score += 1.0 / (RRF_K + a.keywordRank)
                reasons.add("关键词命中 " + "%.0f".format((a.keywordScore ?: 0.0) * 100) + "%，第 " + a.keywordRank + " 名")
            }
            val peopleHit = peopleMatches(record, hints)
            val topicHit = topicMatches(record, hints)
            if (peopleHit > 0) reasons.add("人物对上 $peopleHit 个")
            if (topicHit > 0) reasons.add("主题对上 $topicHit 个")
            score *= 1.0 + PEOPLE_BOOST * peopleHit + TOPIC_BOOST * topicHit
            out.add(RecallCandidate(record, a.vectorScore, a.keywordScore, score, reasons))
        }
        val ranked = out.sortedWith(compareByDescending<RecallCandidate> { it.score }.thenByDescending { it.record.id })
            .take(limits.topK)
        return RecallOutcome(ranked, readable.size, vectorHits.isNotEmpty(), keywordHits.isNotEmpty())
    }

    // 向量一批一批读：只算能读的、长度对得上的，扫完留前 topK
    private suspend fun scanVectors(readable: Set<Long>, q: QueryVector, limits: RecallLimits): List<Scored> {
        if (limits.vectorBatch <= 0 || q.vector.isEmpty()) return emptyList()
        val top = TopK(limits.topK)
        var afterId = 0L
        while (true) {
            val batch = store.embeddingBatch(q.modelId, afterId, limits.vectorBatch)
            if (batch.isEmpty()) break
            for (e in batch) {
                if (e.memoryId !in readable) continue
                val v = VectorCodec.decode(e.vector)
                if (v.size != q.vector.size) continue
                val s = VectorMath.cosine(q.vector, v)
                if (s.isNaN()) continue
                top.offer(e.memoryId, s)
            }
            afterId = batch.last().id
            if (batch.size < limits.vectorBatch) break
        }
        return top.sortedDescending()
    }

    // 关键词：用「两个字一组」的全文索引找，只留能读的；命中的组数占检索词组数的比例就是得分
    private suspend fun keywordRank(readable: Set<Long>, query: RecallQuery, limits: RecallLimits): List<Scored> {
        val qTokens = CjkBigramTokenizer.tokens(query.text).distinct()
        if (qTokens.isEmpty() || limits.keywordCandidates <= 0) return emptyList()
        val ids = store.keywordIds(CjkBigramTokenizer.matchQuery(query.text, anyWord = true))
            .filter { it in readable }
            .sortedDescending()
            .take(limits.keywordCandidates)
        val scored = ArrayList<Scored>()
        for (id in ids) {
            val record = store.record(id) ?: continue
            val tokens = CjkBigramTokenizer.tokens(record.content + " " + record.summary).toHashSet()
            val hit = qTokens.count { it in tokens }
            if (hit > 0) scored.add(Scored(id, hit.toDouble() / qTokens.size))
        }
        return scored
            .sortedWith(compareByDescending<Scored> { it.score }.thenByDescending { it.id })
            .take(limits.topK)
    }

    private fun inTimeWindow(record: MemoryRecordEntity, hints: RecallHints): Boolean {
        if (hints.timeFrom == null && hints.timeTo == null) return true
        val start = record.eventTimeStart ?: record.eventTimeEnd ?: return true
        val end = record.eventTimeEnd ?: start
        val from = hints.timeFrom ?: Long.MIN_VALUE
        val to = hints.timeTo ?: Long.MAX_VALUE
        return end >= from && start <= to
    }

    private fun peopleMatches(record: MemoryRecordEntity, hints: RecallHints): Int {
        if (hints.peopleTokens.isEmpty()) return 0
        val people = MemoryListCodec.decode(record.peopleIds).toHashSet()
        return hints.peopleTokens.distinct().count { it in people }
    }

    private fun topicMatches(record: MemoryRecordEntity, hints: RecallHints): Int {
        if (hints.topics.isEmpty()) return 0
        val topics = MemoryListCodec.decode(record.topicTags).map { it.lowercase() }.toHashSet()
        return hints.topics.map { it.lowercase() }.distinct().count { it in topics }
    }

    private class Acc {
        var vectorScore: Double? = null
        var vectorRank = 0
        var keywordScore: Double? = null
        var keywordRank = 0
    }

    companion object {
        // 名次倒数合并里常用的平滑数，让第一名和第二名的差距不要太夸张
        const val RRF_K = 60
        const val PEOPLE_BOOST = 0.15
        const val TOPIC_BOOST = 0.10
    }
}
