package com.island.phone.ai.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemorySummaryParserTest {

    private val names = NameBook.ofIds(mapOf("小周" to "u1", "阿远" to "c1"))

    private fun parse(raw: String, kind: MemorySummaryKind = MemorySummaryKind.CHAT) =
        MemorySummaryParser.parse(raw, kind, names)

    private fun items(r: ParseOutcome<List<MemoryCandidate>>): List<MemoryCandidate> = when (r) {
        is ParseOutcome.Ok -> r.value
        is ParseOutcome.Failed -> throw AssertionError("应该成功，却失败了：${r.reason} ${r.detail}")
    }

    private fun failReason(r: ParseOutcome<List<MemoryCandidate>>): FailReason = when (r) {
        is ParseOutcome.Ok -> throw AssertionError("应该失败，却成功了")
        is ParseOutcome.Failed -> r.reason
    }

    private fun rescued(r: ParseOutcome<List<MemoryCandidate>>): Boolean =
        (r as? ParseOutcome.Ok<*>)?.rescued == true

    @Test
    fun normalSummaryIsAccepted() {
        val r = parse(
            """{"items":[{"memory_type":"event","content":"小周和阿远约好周六去看海。","feeling":"有点期待",
            "event_time":{"start":"2026-05-01","end":null,"precision":"day","basis":"stated_in_text"},
            "people":["小周","阿远"],"importance":4,"confidence":0.8,"is_commitment":true,
            "commitment":{"description":"周六去看海","due_at":"2026-05-03"},"topics":["约定"],"uncertainties":[]}]}""",
        )
        val list = items(r)
        assertEquals(1, list.size)
        val m = list[0]
        assertEquals("event", m.memoryType)
        assertEquals("小周和阿远约好周六去看海。", m.content)
        assertEquals("有点期待", m.feeling)
        assertEquals("2026-05-01", m.eventTime.start)
        assertNull(m.eventTime.end)
        assertEquals("day", m.eventTime.precision)
        assertEquals("stated_in_text", m.eventTime.basis)
        assertEquals(listOf("u1", "c1"), m.people.map { it.id })
        assertEquals(4, m.importance)
        assertEquals(0.8, m.confidence, 0.0001)
        assertFalse(m.confidenceGuessed)
        assertTrue(m.isCommitment)
        assertEquals("周六去看海", m.commitment?.description)
        assertEquals("2026-05-03", m.commitment?.dueAt)
        assertEquals(listOf("约定"), m.topics)
        assertTrue(m.uncertainties.isEmpty())
        assertFalse(rescued(r))
    }

    @Test
    fun emptyItemsMeansNothingWorthRemembering() {
        val r = parse("""{"items":[]}""")
        assertTrue(items(r).isEmpty())
    }

    @Test
    fun bareArrayIsAccepted() {
        val list = items(parse("""[{"content":"小周和阿远去了海边"}]"""))
        assertEquals(1, list.size)
        assertEquals("小周和阿远去了海边", list[0].content)
    }

    @Test
    fun wordsAndCodeBlockAroundItAreIgnored() {
        val r = parse(
            "好的，以下是整理结果：\n```json\n{\"items\":[{\"content\":\"小周和阿远去了海边\",\"memory_type\":\"event\"}]}\n```\n希望对你有帮助",
        )
        assertEquals(1, items(r).size)
        assertTrue(rescued(r))
    }

    @Test
    fun oldSixFieldFormatIsNoLongerAccepted() {
        val r = parse(
            """{"memories":[{"content":"阿远答应周日打电话","feeling":"安心","weight":4,"people":["阿远"],
            "promise":"周日打电话","when":"周日晚上"}]}""",
        )
        assertEquals(FailReason.INVALID, failReason(r))
    }

    @Test
    fun itemWithoutContentRejectsTheWholeReply() {
        val r = parse("""{"items":[{"content":"小周喜欢海边"},{"memory_type":"event"}]}""")
        assertEquals(FailReason.INVALID, failReason(r))
    }

    @Test
    fun itemThatIsNotAnObjectRejectsTheWholeReply() {
        val r = parse("""{"items":["随便一句话"]}""")
        assertEquals(FailReason.INVALID, failReason(r))
    }

    @Test
    fun truncatedReplyIsRejected() {
        val r = parse("""{"items":[{"content":"小周和阿远去了海边","memory_type":"event"},{"content":"后面被截""")
        assertEquals(FailReason.TRUNCATED, failReason(r))
    }

    @Test
    fun wrongValuesAreFixedByTheFallbackTable() {
        val r = parse("""{"items":[{"content":"小周喜欢海边","memory_type":"事实","importance":9,"confidence":2}]}""")
        val m = items(r).single()
        assertEquals("semantic", m.memoryType)
        assertEquals(5, m.importance)
        assertEquals(1.0, m.confidence, 0.0001)
        assertFalse(m.confidenceGuessed)
        assertTrue(rescued(r))
    }

    @Test
    fun missingValuesGetDefaultsAndLowConfidenceIsMarked() {
        val r = parse("""{"items":[{"content":"小周喜欢海边"}]}""")
        val m = items(r).single()
        assertEquals("event", m.memoryType)
        assertEquals(3, m.importance)
        assertEquals(0.5, m.confidence, 0.0001)
        assertTrue(m.confidenceGuessed)
        assertFalse(m.isCommitment)
        assertNull(m.commitment)
        assertTrue(m.eventTime.isEmpty)
        assertEquals("unknown", m.eventTime.precision)
        assertFalse(rescued(r))
    }

    @Test
    fun commitmentWithoutDueDateOrDescriptionStillWorks() {
        val r = parse(
            """{"items":[{"content":"阿远说下次带小周去山顶","is_commitment":true},
            {"content":"小周要阿远周六来","is_commitment":true,"commitment":{"description":"周六来"}}]}""",
        )
        val list = items(r)
        assertEquals("阿远说下次带小周去山顶", list[0].commitment?.description)
        assertNull(list[0].commitment?.dueAt)
        assertEquals("周六来", list[1].commitment?.description)
        assertNull(list[1].commitment?.dueAt)
        assertTrue(rescued(r))
    }

    @Test
    fun peopleThatCannotBeMatchedAreMarkedUnknown() {
        val m = items(parse("""{"items":[{"content":"小周遇到了路人甲","people":["小周","路人甲"]}]}""")).single()
        assertEquals(2, m.people.size)
        assertEquals("u1", m.people[0].id)
        assertFalse(m.people[0].unknown)
        assertEquals("路人甲", m.people[1].name)
        assertTrue(m.people[1].unknown)
    }

    @Test
    fun dreamNeedsDreamWordsInContent() {
        val r = parse("""{"items":[{"content":"小周在海边散步"}]}""", MemorySummaryKind.DREAM)
        assertEquals(FailReason.INVALID, failReason(r))
    }

    @Test
    fun dreamIsNeverACommitmentAndTimeIsLeftToTheApp() {
        val r = parse(
            """{"items":[{"memory_type":"commitment","content":"阿远梦见和小周在海边散步","is_commitment":true,
            "commitment":{"description":"去海边","due_at":"2026-06-01"},
            "event_time":{"start":"2026-05-01","precision":"day","basis":"inferred"}}]}""",
            MemorySummaryKind.DREAM,
        )
        val m = items(r).single()
        assertEquals("event", m.memoryType)
        assertFalse(m.isCommitment)
        assertNull(m.commitment)
        assertTrue(m.eventTime.isEmpty)
        assertTrue(rescued(r))
    }

    @Test
    fun eventTimeAsPlainTextIsTakenAsStart() {
        val m = items(parse("""{"items":[{"content":"小周和阿远去了海边","event_time":"2026-05-01"}]}""")).single()
        assertEquals("2026-05-01", m.eventTime.start)
        assertEquals("unknown", m.eventTime.precision)
        assertEquals("unknown", m.eventTime.basis)
    }

    @Test
    fun refusalIsAFailureNotAnEmptyResult() {
        assertEquals(FailReason.REFUSAL, failReason(parse("抱歉，我无法完成这个请求")))
    }

    @Test
    fun emptyReplyIsAFailureNotAnEmptyResult() {
        assertEquals(FailReason.EMPTY, failReason(parse("")))
        assertEquals(FailReason.EMPTY, failReason(parse("<think>想一想</think>")))
    }

    @Test
    fun plainTextWithoutStructureIsAFailure() {
        assertEquals(FailReason.UNPARSEABLE, failReason(parse("今天他们去了海边，聊得很开心")))
    }
}
