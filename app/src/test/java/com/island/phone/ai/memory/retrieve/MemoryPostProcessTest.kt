package com.island.phone.ai.memory.retrieve

import com.island.phone.data.db.memory.MemoryLinkEntity
import com.island.phone.data.db.memory.MemoryLinkType
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryPostProcessTest {

    private val day = 86_400_000L
    private val now = 100 * day

    private fun rec(
        id: Long,
        status: Int = MemoryStatus.ACTIVE,
        ownerId: Long = 1,
        day: Long? = null,
        topic: String? = null,
        validTo: Long? = null,
        confidence: Double = 0.9,
        content: String = "内容$id",
    ) = MemoryRecordEntity(
        id = id,
        ownerScope = MemoryOwnerScope.CHARACTER,
        ownerId = ownerId,
        visibility = 0,
        sourceApp = "chat",
        sourceType = "chat",
        eventTimeStart = day?.let { it * 86_400_000L + 3_600_000L },
        recordedAt = 0,
        updatedAt = 0,
        timePrecision = 3,
        timezone = "UTC",
        content = content,
        summary = "摘要$id",
        topicTags = if (topic == null) "[]" else "[\"$topic\"]",
        importance = 3,
        confidence = confidence,
        memoryType = 0,
        status = status,
        validTo = validTo,
        contentHash = "h$id",
    )

    private fun cand(r: MemoryRecordEntity, score: Double) = RecallCandidate(r, null, null, score, emptyList())

    private class FakeStore(val records: Map<Long, MemoryRecordEntity>, val links: List<MemoryLinkEntity>) : PostStore {
        override suspend fun linksOf(memoryId: Long) = links.filter { it.fromId == memoryId || it.toId == memoryId }
        override suspend fun record(id: Long) = records[id]
    }

    private fun run(
        cands: List<RecallCandidate>,
        links: List<MemoryLinkEntity> = emptyList(),
        extra: List<MemoryRecordEntity> = emptyList(),
        askingPast: Boolean = false,
        readable: Set<Long>? = null,
        limits: PostLimits = PostLimits(topK = 10, expandLimit = 0, diversityHead = 0),
    ): PostResult = runBlocking {
        val all = (cands.map { it.record } + extra).associateBy { it.id }
        val ctx = PostContext(now, askingPast, readable ?: all.keys)
        MemoryPostProcess(FakeStore(all, links)).process(cands, ctx, limits)
    }

    @Test
    fun supersededOnlyWhenAskingPast() {
        val old = cand(rec(1, status = MemoryStatus.SUPERSEDED), 0.9)
        val cur = cand(rec(2), 0.8)
        val normal = run(listOf(old, cur))
        assertEquals(listOf(2L), normal.injected.map { it.record.id })
        val past = run(listOf(old, cur), askingPast = true)
        assertEquals(listOf(1L, 2L), past.injected.map { it.record.id })
        assertEquals("历史", past.injected[0].marker)
    }

    @Test
    fun expiredSegmentDroppedUnlessAskingPast() {
        val expired = cand(rec(1, validTo = now - 1), 0.9)
        assertTrue(run(listOf(expired)).injected.isEmpty())
        assertEquals(1, run(listOf(expired), askingPast = true).injected.size)
    }

    @Test
    fun sameEventKeepsBestButDisputedKeepsBoth() {
        val a = cand(rec(1), 0.9)
        val b = cand(rec(2), 0.5)
        val link = listOf(MemoryLinkEntity(fromId = 1, toId = 2, linkType = MemoryLinkType.SAME_EVENT))
        assertEquals(listOf(1L), run(listOf(a, b), link).injected.map { it.record.id })
        val da = cand(rec(1, status = MemoryStatus.DISPUTED), 0.9)
        val db = cand(rec(2, status = MemoryStatus.DISPUTED), 0.5)
        assertEquals(2, run(listOf(da, db), link).injected.size)
    }

    @Test
    fun expandOnlyReadableSameOwnerAndWithinLimit() {
        val a = cand(rec(1), 1.0)
        val next = rec(2)
        val secret = rec(3)
        val other = rec(4, ownerId = 9)
        val links = listOf(
            MemoryLinkEntity(fromId = 1, toId = 2, linkType = MemoryLinkType.FOLLOW_UP),
            MemoryLinkEntity(fromId = 1, toId = 3, linkType = MemoryLinkType.FOLLOW_UP),
            MemoryLinkEntity(fromId = 1, toId = 4, linkType = MemoryLinkType.FOLLOW_UP),
        )
        val result = run(
            listOf(a),
            links,
            extra = listOf(next, secret, other),
            readable = setOf(1L, 2L, 4L),
            limits = PostLimits(topK = 10, expandLimit = 5, diversityHead = 0),
        )
        assertEquals(listOf(1L, 2L), result.injected.map { it.record.id })
        val capped = run(
            listOf(a),
            listOf(MemoryLinkEntity(fromId = 1, toId = 2, linkType = MemoryLinkType.FOLLOW_UP)),
            extra = listOf(next),
            limits = PostLimits(topK = 10, expandLimit = 0, diversityHead = 0),
        )
        assertEquals(listOf(1L), capped.injected.map { it.record.id })
    }

    @Test
    fun diversityBringsInDifferentDay() {
        val c1 = cand(rec(1, day = 10), 0.9)
        val c2 = cand(rec(2, day = 10), 0.8)
        val c3 = cand(rec(3, day = 10), 0.7)
        val c4 = cand(rec(4, day = 20), 0.6)
        val result = run(
            listOf(c1, c2, c3, c4),
            limits = PostLimits(topK = 3, expandLimit = 0, diversityHead = 3),
        )
        assertEquals(listOf(1L, 2L, 4L), result.injected.map { it.record.id })
        assertTrue(result.dropped.any { it.record.id == 3L })
    }

    @Test
    fun rerankerFallsBackAndReorders() = runBlocking {
        val cands = listOf(cand(rec(1), 0.9), cand(rec(2), 0.5))
        val q = RecallQuery("问题")
        val none = MemoryReranker(null).rerank(q, cands)
        assertFalse(none.usedRemote)
        assertEquals(listOf(1L, 2L), none.candidates.map { it.record.id })
        val broken = MemoryReranker(object : RerankClient {
            override suspend fun rerank(query: String, documents: List<String>): List<Double>? = null
        }).rerank(q, cands)
        assertFalse(broken.usedRemote)
        assertEquals(listOf(1L, 2L), broken.candidates.map { it.record.id })
        val good = MemoryReranker(object : RerankClient {
            override suspend fun rerank(query: String, documents: List<String>): List<Double>? = listOf(0.1, 0.8)
        }).rerank(q, cands)
        assertTrue(good.usedRemote)
        assertEquals(listOf(2L, 1L), good.candidates.map { it.record.id })
    }
}
