package com.island.phone.ai.memory.validate

import com.island.phone.ai.memory.input.MemoryInput
import com.island.phone.ai.parse.MemoryCandidate
import com.island.phone.ai.parse.MemoryCommitment
import com.island.phone.ai.parse.MemoryEventTime
import com.island.phone.ai.parse.PersonRef
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemoryType
import com.island.phone.data.db.memory.TimePrecision
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryValidatorTest {
    private val utc = ZoneId.of("UTC")

    private fun ms(y: Int, m: Int = 1, d: Int = 1, h: Int = 0, mi: Int = 0, s: Int = 0): Long =
        LocalDateTime.of(y, m, d, h, mi, s).atZone(utc).toInstant().toEpochMilli()

    private val input = MemoryInput(
        sourceApp = "chat", scene = "chat", taskKey = "chat_summary",
        ownerScope = MemoryOwnerScope.CHARACTER, ownerId = 1L, sourceKey = "chat:1",
        fromRecordId = 1, toRecordId = 10,
        startTime = ms(2025, 3, 1, 9), endTime = ms(2025, 3, 1, 18),
    )

    private fun cand(
        type: String = "event",
        content: String = "一起去了海边",
        feeling: String? = null,
        time: MemoryEventTime = MemoryEventTime.EMPTY,
        people: List<PersonRef> = emptyList(),
        guessed: Boolean = false,
        commitment: MemoryCommitment? = null,
        uncertainties: List<String> = emptyList(),
    ) = MemoryCandidate(
        memoryType = type, content = content, feeling = feeling, eventTime = time, people = people,
        importance = 3, confidence = 0.8, confidenceGuessed = guessed,
        isCommitment = commitment != null, commitment = commitment,
        topics = emptyList(), uncertainties = uncertainties,
    )

    private fun one(c: MemoryCandidate) = MemoryValidator.validate(listOf(c), input, utc).single()

    @Test
    fun emptyTimeIsFilledFromTheSourceRecord() {
        val v = one(cand())
        assertEquals(input.startTime, v.eventStart)
        assertEquals(input.endTime, v.eventEnd)
        assertEquals(TimePrecision.SECOND, v.timePrecision)
        assertEquals(MemoryValidator.BASIS_SOURCE, v.timeBasis)
        assertNull(v.rawTimeText)
    }

    @Test
    fun dateIsNeverFinerThanTheOriginalWords() {
        val v = one(cand(time = MemoryEventTime("2025-03", "2025-03", "day", "stated")))
        assertEquals(TimePrecision.MONTH, v.timePrecision)
        assertEquals(ms(2025, 3, 1), v.eventStart)
    }

    @Test
    fun dateIsNeverFinerThanTheModelSaidItIs() {
        val v = one(cand(time = MemoryEventTime("2025-03-04 10:30:15", null, "day", "stated")))
        assertEquals(TimePrecision.DAY, v.timePrecision)
        assertEquals(ms(2025, 3, 4), v.eventStart)
        assertNull(v.eventEnd)
    }

    @Test
    fun unreadableDateKeepsTheOriginalWordsAndIsNotMadeUp() {
        val v = one(cand(time = MemoryEventTime("某年春天", null, "year", "inferred")))
        assertNull(v.eventStart)
        assertNull(v.eventEnd)
        assertEquals(TimePrecision.UNKNOWN, v.timePrecision)
        assertEquals("unknown", v.timeBasis)
        assertEquals("某年春天", v.rawTimeText)
    }

    @Test
    fun halfReadableRangeKeepsTheReadablePart() {
        val v = one(cand(time = MemoryEventTime("2025-03-04", "不久之后", "day", "stated")))
        assertEquals(ms(2025, 3, 4), v.eventStart)
        assertNull(v.eventEnd)
        assertEquals("不久之后", v.rawTimeText)
        assertEquals(TimePrecision.DAY, v.timePrecision)
    }

    @Test
    fun inferredBasisIsKeptSoItIsNotPassedOffAsExact() {
        val v = one(cand(time = MemoryEventTime("2025-03", null, "month", "inferred")))
        assertEquals("inferred", v.timeBasis)
    }

    @Test
    fun uncertainOrGuessedConfidenceBecomesPending() {
        assertEquals(MemoryStatus.ACTIVE, one(cand()).status)
        assertEquals(MemoryStatus.PENDING, one(cand(uncertainties = listOf("不确定是哪天"))).status)
        assertEquals(MemoryStatus.PENDING, one(cand(guessed = true)).status)
    }

    @Test
    fun datedCommitmentNeedsACalendarLinkAndUndatedDoesNot() {
        val dated = one(cand(commitment = MemoryCommitment("周五一起吃饭", "2025-03-07")))
        assertEquals(MemoryType.COMMITMENT, dated.memoryType)
        assertTrue(dated.needsCalendarLink)
        assertEquals("周五一起吃饭", dated.commitment?.description)

        val undated = one(cand(commitment = MemoryCommitment("有空去看展", null)))
        assertEquals(MemoryType.COMMITMENT, undated.memoryType)
        assertFalse(undated.needsCalendarLink)
    }

    @Test
    fun typesAreMappedAndUnknownOnesBecomeEvents() {
        assertEquals(MemoryType.PREFERENCE, one(cand(type = "preference")).memoryType)
        assertEquals(MemoryType.MILESTONE, one(cand(type = "milestone")).memoryType)
        assertEquals(MemoryType.SEMANTIC, one(cand(type = "semantic")).memoryType)
        assertEquals(MemoryType.EVENT, one(cand(type = "乱写的")).memoryType)
    }

    @Test
    fun unknownPeopleKeepTheirNamesAndAreNotGivenNewIds() {
        val v = one(cand(people = listOf(PersonRef("小明", "char:1"), PersonRef("路人甲", null))))
        assertEquals(listOf("char:1", "unknown:路人甲"), v.peopleTokens())
    }

    @Test
    fun feelingStaysSeparateFromTheFact() {
        val v = one(cand(content = "一起去了海边", feeling = "很开心"))
        assertEquals("一起去了海边", v.content)
        assertEquals("很开心", v.feeling)
    }
}
