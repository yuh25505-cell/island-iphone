package com.island.phone.ai.memory.retrieve

import kotlinx.coroutines.CancellationException

// 重排接口的请求动作。返回每份文字的分数（和传进去的顺序一一对应）；请求失败返回空
interface RerankClient {
    suspend fun rerank(query: String, documents: List<String>): List<Double>?
}

class RerankResult(val candidates: List<RecallCandidate>, val usedRemote: Boolean, val note: String)

// 重排（P7-3）：没配置重排接口、请求失败、返回的分数对不上，一律回退到召回时已经算好的本地融合排序，聊天照常
class MemoryReranker(private val client: RerankClient?) {

    suspend fun rerank(query: RecallQuery, candidates: List<RecallCandidate>): RerankResult {
        if (client == null) return RerankResult(candidates, false, "没配置重排，用本地融合排序")
        if (candidates.size < 2) return RerankResult(candidates, false, "候选不到两条，不用重排")
        val scores = try {
            client.rerank(query.text, candidates.map { it.record.content })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (scores == null || scores.size != candidates.size || scores.any { it.isNaN() || it.isInfinite() }) {
            return RerankResult(candidates, false, "重排没成功，回退到本地融合排序")
        }
        val order = candidates.indices.sortedWith(compareByDescending<Int> { scores[it] }.thenBy { it })
        val out = order.map { i ->
            val c = candidates[i]
            RecallCandidate(
                record = c.record,
                vectorScore = c.vectorScore,
                keywordScore = c.keywordScore,
                score = scores[i],
                reasons = c.reasons + ("重排分数 " + "%.3f".format(scores[i])),
            )
        }
        return RerankResult(out, true, "已用重排接口排序")
    }
}
