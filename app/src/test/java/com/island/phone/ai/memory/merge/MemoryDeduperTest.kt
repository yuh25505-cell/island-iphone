package com.island.phone.ai.memory.merge

import com.island.phone.ai.memory.validate.ValidatedMemory
import com.island.phone.ai.parse.PersonRef
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemoryType
import com.island.phone.data.db.memory.MemoryVisibility
import com.island.phone.data.db.memory.TimePrecision
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryDeduperTest {
    private val utc = ZoneId.of("UTC")

    private fun ms(y: Int, m: Int = 1, d: Int = 1): Long =
        LocalDateTime.of(y, m, d, 0, 0, 0).atZone(utc).toInstant().toEpochMilli()

    private fun mem(
        content: String,
        start: Long?,
        type: Int = MemoryType.EVENT,
        people: List<PersonRef> = listOf(PersonRef("小明", "char:1")),
        topics: List<String> = emptyList(),
    ) = ValidatedMemory(
        memoryType = type, content = content, feeling = null,
        eventStart = start, eventEnd = null, timePrecision = TimePrecision.DAY,
        timeBasis = "stated", rawTimeText = null, people = people,
        importance = 3, confidence = 0.8, status = MemoryStatus.ACTIVE,
        topics = topics, uncertainties = emptyList(), commitment = null, needsCalendarLink = false,
    )

    private fun rec(
        id: Long,
        content: String,
        start: Long?,
        type: Int = MemoryType.EVENT,
        people: List<String> = listOf("char:1"),
        topics: List<String> = emptyList(),
        status: Int = MemoryStatus.ACTIVE,
        owner: Long = 1L,
        edited: Boolean = false,
    ) = MemoryRecordEntity(
        id = id, ownerScope = MemoryOwnerScope.CHARACTER, ownerId = owner,
        visibility = MemoryVisibility.PRIVATE, sourceApp = "chat", sourceType = "chat",
        eventTimeStart = start, eventTimeEnd = null, recordedAt = 0, updatedAt = 0,
        timePrecision = TimePrecision.DAY, timezone = "UTC", content = content, summary = "",
        peopleIds = MemoryListCodec.encode(people), topicTags = MemoryListCodec.encode(topics),
        importance = 2, confidence = 0.6, memoryType = type, status = status,
        contentHash = MemoryFingerprint.hash(content), editedByUser = edited,
    )

    private fun decide(m: ValidatedMemory, vararg existing: MemoryRecordEntity) =
        MemoryDeduper.decide(m, MemoryOwnerScope.CHARACTER, 1L, existing.toList(), utc)

    // ---------- 指纹相同 ----------

    @Test
    fun sameWordsIgnoringPunctuationIsADuplicate() {
        val d = decide(mem("一起去了海边", ms(2025, 3, 1)), rec(7, "一起去了海边。", ms(2025, 3, 1)))
        assertEquals(7L, (d as DedupDecision.Duplicate).existingId)
    }

    @Test
    fun fingerprintIgnoresSpacesPunctuationAndCase() {
        assertEquals(MemoryFingerprint.hash("Hello, 世界!"), MemoryFingerprint.hash("hello 世界"))
    }

    // ---------- 永远不跨角色、不碰已作废的 ----------

    @Test
    fun anotherOwnersMemoryIsNeverTouched() {
        val d = decide(mem("一起去了海边", ms(2025, 3, 1)), rec(7, "一起去了海边", ms(2025, 3, 1), owner = 2L))
        assertTrue(d is DedupDecision.Add)
    }

    @Test
    fun supersededAndArchivedMemoriesAreIgnored() {
        val old = rec(7, "一起去了海边", ms(2025, 3, 1), status = MemoryStatus.SUPERSEDED)
        assertTrue(decide(mem("一起去了海边", ms(2025, 3, 1)), old) is DedupDecision.Add)
    }

    // ---------- 事件类：同一件事的补充 ----------

    @Test
    fun sameDaySamePersonSimilarWordsAreMerged() {
        val existing = rec(7, "周六和小明一起去海边玩了", ms(2025, 3, 1))
        val m = mem(
            "周六和小明一起去了海边", ms(2025, 3, 1),
            people = listOf(PersonRef("小明", "char:1"), PersonRef("小红", "char:2")),
        )
        val d = decide(m, existing) as DedupDecision.Merge
        assertEquals(7L, d.existingId)
        assertEquals(listOf("char:1", "char:2"), d.plan.people)
        assertEquals(3, d.plan.importance)
        assertEquals(0.8, d.plan.confidence, 0.0001)
        assertTrue(d.plan.content!!.contains("；"))
    }

    @Test
    fun moreCompleteNewTextReplacesTheOldOne() {
        val d = decide(mem("周六去了海边玩", ms(2025, 3, 1)), rec(7, "去了海边", ms(2025, 3, 1))) as DedupDecision.Merge
        assertEquals("周六去了海边玩", d.plan.content)
    }

    @Test
    fun textAlreadyContainedIsNotRepeated() {
        val d = decide(mem("去了海边", ms(2025, 3, 1)), rec(7, "周六去了海边玩", ms(2025, 3, 1), topics = listOf("出游")))
        // 指纹不同、相似度够高：合并，但正文不动
        assertNull((d as DedupDecision.Merge).plan.content)
    }

    @Test
    fun memoryEditedByTheUserKeepsItsText() {
        val d = decide(
            mem("周六和小明一起去了海边", ms(2025, 3, 1)),
            rec(7, "周六和小明一起去海边玩了", ms(2025, 3, 1), edited = true),
        ) as DedupDecision.Merge
        assertNull(d.plan.content)
    }

    @Test
    fun differentDayDifferentPersonOrDifferentStoryIsNotMerged() {
        val existing = rec(7, "周六和小明一起去海边玩了", ms(2025, 3, 1))
        // 不同的一天
        assertTrue(decide(mem("周六和小明一起去了海边", ms(2025, 3, 8)), existing) is DedupDecision.Add)
        // 不同的人
        assertTrue(
            decide(mem("周六和小明一起去了海边", ms(2025, 3, 1), people = listOf(PersonRef("小红", "char:2"))), existing)
                is DedupDecision.Add,
        )
        // 同一天同一个人，但说的是另一件事
        assertTrue(decide(mem("一起看了电影", ms(2025, 3, 1)), existing) is DedupDecision.Add)
    }

    @Test
    fun unknownTimeIsNeverMerged() {
        val existing = rec(7, "周六和小明一起去海边玩了", ms(2025, 3, 1))
        assertTrue(decide(mem("周六和小明一起去了海边", null), existing) is DedupDecision.Add)
    }

    // ---------- 状态类：取代、历史、争议 ----------

    private val home = listOf("住址")

    @Test
    fun newerStateSupersedesTheOldOne() {
        val old = rec(7, "住在北京", ms(2024, 1, 1), type = MemoryType.STATE, topics = home)
        val d = decide(mem("住在上海", ms(2025, 3, 1), type = MemoryType.STATE, topics = home), old) as DedupDecision.Supersede
        assertEquals(7L, d.oldId)
        assertEquals(ms(2025, 3, 1), d.changeAt)
    }

    @Test
    fun earlierStateIsKeptAsAHistoricalPeriod() {
        val current = rec(7, "住在北京", ms(2024, 1, 1), type = MemoryType.STATE, topics = home)
        val d = decide(mem("住在广州", ms(2023, 1, 1), type = MemoryType.STATE, topics = home), current) as DedupDecision.Historical
        assertEquals(ms(2024, 1, 1), d.validTo)
    }

    @Test
    fun contradictionAtTheSameTimeIsDisputed() {
        val old = rec(7, "住在北京", ms(2024, 1, 1), type = MemoryType.STATE, topics = home)
        val d = decide(mem("住在上海", ms(2024, 1, 1), type = MemoryType.STATE, topics = home), old) as DedupDecision.Dispute
        assertEquals(7L, d.existingId)
    }

    @Test
    fun differentTopicOrNoTopicOrNoTimeIsJustAdded() {
        val old = rec(7, "住在北京", ms(2024, 1, 1), type = MemoryType.STATE, topics = home)
        assertTrue(decide(mem("喜欢游泳", ms(2025, 3, 1), type = MemoryType.STATE, topics = listOf("爱好")), old) is DedupDecision.Add)
        assertTrue(decide(mem("住在上海", ms(2025, 3, 1), type = MemoryType.STATE), old) is DedupDecision.Add)
        assertTrue(decide(mem("住在上海", null, type = MemoryType.STATE, topics = home), old) is DedupDecision.Add)
    }
}
