package com.island.phone.ai.memory.retrieve

import com.island.phone.ai.memory.embed.VectorCodec
import com.island.phone.ai.memory.merge.MemoryListCodec
import com.island.phone.core.text.CjkBigramTokenizer
import com.island.phone.data.db.memory.MemoryEmbeddingEntity
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemoryType
import com.island.phone.data.db.memory.MemoryVisibility
import com.island.phone.data.db.memory.TimePrecision
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridRecallTest {

    private fun record(
        id: Long,
        ownerId: Long,
        content: String,
        start: Long? = null,
        people: List<String> = emptyList(),
        topics: List<String> = emptyList(),
    ) = MemoryRecordEntity(
        id = id,
        ownerScope = MemoryOwnerScope.CHARACTER,
        ownerId = ownerId,
        visibility = MemoryVisibility.PRIVATE,
        sourceApp = "chat",
        sourceType = "chat",
        eventTimeStart = start,
        recordedAt = 1L,
        updatedAt = 1L,
        timePrecision = TimePrecision.DAY,
        timezone = "UTC",
        content = content,
        summary = content,
        peopleIds = MemoryListCodec.encode(people),
        topicTags = MemoryListCodec.encode(topics),
        importance = 3,
        confidence = 0.9,
        memoryType = MemoryType.EVENT,
        contentHash = "h" + id,
    )

    private fun embedding(id: Long, memoryId: Long, vararg v: Float, model: String = "m1") = MemoryEmbeddingEntity(
        id = id,
        memoryId = memoryId,
        modelId = model,
        dimension = v.size,
        version = 1,
        vector = VectorCodec.encode(floatArrayOf(*v)),
        createdAt = 1L,
    )

    private class FakeStore(
        val records: List<MemoryRecordEntity>,
        val embeddings: List<MemoryEmbeddingEntity>,
    ) : RecallStore {
        var batchCalls = 0

        override suspend fun resolve(scope: MemoryReadScope): ScopeResolution =
            MemoryScopeRules.resolve(scope, emptyList())

        override suspend fun readableIds(scope: MemoryReadScope, resolution: ScopeResolution): Set<Long> =
            records.filter { MemoryScopeRules.allows(scope, resolution, it) }.map { it.id }.toSet()

        override suspend fun embeddingBatch(modelId: String, afterId: Long, limit: Int): List<MemoryEmbeddingEntity> {
            batchCalls++
            return embeddings.filter { it.modelId == modelId && !it.stale && it.id > afterId }
                .sortedBy { it.id }.take(limit)
        }

        override suspend fun keywordIds(matchQuery: String): List<Long> {
            val q = CjkBigramTokenizer.tokens(matchQuery.replace("\"", " ").replace(" OR ", " ")).toSet()
            return records.filter { r -> CjkBigramTokenizer.tokens(r.content).any { it in q } }.map { it.id }
        }

        override suspend fun record(id: Long): MemoryRecordEntity? = records.firstOrNull { it.id == id }
    }

    private val scope = MemoryReadScope(appId = "chat", sceneId = "private_chat", characterId = 10)
    private val limits = RecallLimits(topK = 3, vectorBatch = 2, keywordCandidates = 10)

    private fun recall(
        store: RecallStore,
        text: String,
        vector: QueryVector?,
        limits: RecallLimits = this.limits,
        hints: RecallHints = RecallHints(),
    ) = runBlocking { HybridRecall(store).recall(scope, RecallQuery(text), vector, limits, hints) }

    @Test
    fun vectorSearchOnlySeesMemoriesTheCharacterMayRead() {
        val store = FakeStore(
            records = listOf(record(1, 10, "甲"), record(2, 20, "乙")),
            embeddings = listOf(embedding(1, 1, 1f, 0f), embedding(2, 2, 1f, 0f)),
        )
        val out = recall(store, "", QueryVector("m1", floatArrayOf(1f, 0f)))
        assertEquals(listOf(1L), out.candidates.map { it.record.id })
        assertEquals(1, out.readableCount)
    }

    @Test
    fun vectorsAreReadInBatchesAndAllBatchesAreScanned() {
        val records = (1L..5L).map { record(it, 10, "x$it") }
        val embeddings = (1L..5L).map { embedding(it, it, it.toFloat(), 1f) }
        val store = FakeStore(records, embeddings)
        val out = recall(store, "", QueryVector("m1", floatArrayOf(5f, 1f)), RecallLimits(5, 2, 10))
        assertEquals(5, out.candidates.size)
        assertEquals(5L, out.candidates.first().record.id)
        assertTrue(store.batchCalls >= 3)
    }

    @Test
    fun differentModelOrLengthVectorsAreNotMixedIn() {
        val store = FakeStore(
            records = listOf(record(1, 10, "甲"), record(2, 10, "乙"), record(3, 10, "丙")),
            embeddings = listOf(
                embedding(1, 1, 1f, 0f),
                embedding(2, 2, 1f, 0f, 0f),
                embedding(3, 3, 1f, 0f, model = "old"),
            ),
        )
        val out = recall(store, "", QueryVector("m1", floatArrayOf(1f, 0f)))
        assertEquals(listOf(1L), out.candidates.map { it.record.id })
    }

    @Test
    fun staleVectorsDoNotTakePart() {
        val stale = embedding(1, 1, 1f, 0f).copy(stale = true)
        val store = FakeStore(listOf(record(1, 10, "甲")), listOf(stale))
        val out = recall(store, "", QueryVector("m1", floatArrayOf(1f, 0f)))
        assertTrue(out.candidates.isEmpty())
        assertFalse(out.usedVector)
    }

    @Test
    fun keywordSearchWorksWithoutAVectorAndStaysInsideTheReadableRange() {
        val store = FakeStore(
            records = listOf(
                record(1, 10, "我们一起看日出"),
                record(2, 20, "他们一起看日出"),
                record(3, 10, "今天下了大雨"),
            ),
            embeddings = emptyList(),
        )
        val out = recall(store, "看日出", null)
        assertEquals(listOf(1L), out.candidates.map { it.record.id })
        assertFalse(out.usedVector)
        assertTrue(out.usedKeyword)
    }

    @Test
    fun aMemoryFoundByBothRoutesRanksAboveOneFoundByOne() {
        val store = FakeStore(
            records = listOf(record(1, 10, "海边散步"), record(2, 10, "去海边吃饭")),
            embeddings = listOf(embedding(1, 1, 1f, 0f), embedding(2, 2, 0.9f, 0.4f)),
        )
        val out = recall(store, "去海边吃饭", QueryVector("m1", floatArrayOf(1f, 0f)))
        val ids = out.candidates.map { it.record.id }
        assertEquals(setOf(1L, 2L), ids.toSet())
        assertEquals(2L, ids.first())
    }

    @Test
    fun timeWindowDropsMemoriesOutsideItButKeepsUndatedOnes() {
        val store = FakeStore(
            records = listOf(
                record(1, 10, "甲", start = 100L),
                record(2, 10, "乙", start = 900L),
                record(3, 10, "丙", start = null),
            ),
            embeddings = listOf(embedding(1, 1, 1f, 0f), embedding(2, 2, 1f, 0f), embedding(3, 3, 1f, 0f)),
        )
        val out = recall(store, "", QueryVector("m1", floatArrayOf(1f, 0f)), hints = RecallHints(timeFrom = 0L, timeTo = 200L))
        assertEquals(setOf(1L, 3L), out.candidates.map { it.record.id }.toSet())
    }

    @Test
    fun peopleAndTopicMatchesLiftTheScore() {
        val store = FakeStore(
            records = listOf(
                record(1, 10, "甲", people = listOf("char:10"), topics = listOf("旅行")),
                record(2, 10, "乙"),
            ),
            embeddings = listOf(embedding(1, 1, 1f, 0.1f), embedding(2, 2, 1f, 0f)),
        )
        val hints = RecallHints(peopleTokens = listOf("char:10"), topics = listOf("旅行"))
        val out = recall(store, "", QueryVector("m1", floatArrayOf(1f, 0f)), hints = hints)
        assertEquals(1L, out.candidates.first().record.id)
        assertTrue(out.candidates.first().reasons.any { it.contains("人物") })
    }

    @Test
    fun topKCapsTheResultAndZeroGivesNothing() {
        val records = (1L..6L).map { record(it, 10, "x$it") }
        val embeddings = (1L..6L).map { embedding(it, it, it.toFloat(), 1f) }
        val store = FakeStore(records, embeddings)
        val out = recall(store, "", QueryVector("m1", floatArrayOf(6f, 1f)), RecallLimits(2, 4, 10))
        assertEquals(2, out.candidates.size)
        val none = recall(store, "", QueryVector("m1", floatArrayOf(6f, 1f)), RecallLimits(0, 4, 10))
        assertTrue(none.candidates.isEmpty())
    }

    @Test
    fun cosineAndTopKBasics() {
        assertEquals(1.0, VectorMath.cosine(floatArrayOf(1f, 2f), floatArrayOf(2f, 4f)), 1e-9)
        assertEquals(0.0, VectorMath.cosine(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)), 1e-9)
        assertTrue(VectorMath.cosine(floatArrayOf(1f), floatArrayOf(1f, 2f)).isNaN())
        val top = TopK(2)
        top.offer(1, 0.1)
        top.offer(2, 0.9)
        top.offer(3, 0.5)
        assertEquals(listOf(2L, 3L), top.sortedDescending().map { it.id })
    }
}
