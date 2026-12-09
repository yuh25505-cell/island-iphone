package com.island.phone.ai.memory.retrieve

import com.island.phone.data.db.memory.MemoryRecordEntity

// 检索词：由本轮用户输入、最近对话摘要、涉及人物、场景关键词拼成一段
class RecallQuery(val text: String) {
    companion object {
        fun compose(
            userInput: String,
            recentSummary: String = "",
            people: List<String> = emptyList(),
            sceneKeywords: List<String> = emptyList(),
        ): RecallQuery = RecallQuery(
            listOf(userInput, recentSummary, people.joinToString(" "), sceneKeywords.joinToString(" "))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n"),
        )
    }
}

// 检索词对应的向量，以及它是用哪个向量模型算的（只和同一个模型的记忆向量比）
class QueryVector(val modelId: String, val vector: FloatArray)

// 数量都由调用方给（以后来自记忆设置里用户自己填的「记忆深度」等），这里不写默认数字。
// topK：最后留几条；vectorBatch：向量一批读几条；keywordCandidates：关键词命中的最多看几条
class RecallLimits(val topK: Int, val vectorBatch: Int, val keywordCandidates: Int)

// 按人物、主题、时间再筛一遍或加权。都不填就不筛不加权
// peopleTokens 写法和记忆表里一致，比如 char:1；时间窗是事件发生时间，没写时间的记忆不会被时间窗挡掉
class RecallHints(
    val peopleTokens: List<String> = emptyList(),
    val topics: List<String> = emptyList(),
    val timeFrom: Long? = null,
    val timeTo: Long? = null,
)

// 一条召回结果和它为什么排在这里
class RecallCandidate(
    val record: MemoryRecordEntity,
    val vectorScore: Double?,
    val keywordScore: Double?,
    val score: Double,
    val reasons: List<String>,
)

// 一次召回的结果。usedVector 为假表示这次没用上向量（没配好、没算出来或没有向量），只靠关键词
class RecallOutcome(
    val candidates: List<RecallCandidate>,
    val readableCount: Int,
    val usedVector: Boolean,
    val usedKeyword: Boolean,
)
