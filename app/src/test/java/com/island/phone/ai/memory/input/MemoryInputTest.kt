package com.island.phone.ai.memory.input

import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryWatermarkEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryInputTest {

    private fun input(
        task: String = "chat_summary",
        allow: Boolean = true,
        from: Long = 1,
        to: Long = 10,
        manual: String? = null,
    ) = MemoryInput(
        sourceApp = "chat", scene = "chat", taskKey = task,
        ownerScope = MemoryOwnerScope.CHARACTER, ownerId = 1L, sourceKey = "chat:1",
        fromRecordId = from, toRecordId = to, startTime = 100, endTime = 200,
        allowMemory = allow, manualText = manual,
    )

    private fun reason(r: MemoryIntakeResult) = (r as MemoryIntakeResult.Rejected).reason

    @Test
    fun normalInputIsAccepted() {
        assertTrue(MemoryIntake.check(input()) is MemoryIntakeResult.Accepted)
    }

    @Test
    fun theaterIsRejected() {
        assertEquals(MemoryRejectReason.NOT_REMEMBERED, reason(MemoryIntake.check(input(task = "dream_theater"))))
    }

    @Test
    fun memoryOffIsRejected() {
        assertEquals(MemoryRejectReason.MEMORY_OFF, reason(MemoryIntake.check(input(allow = false))))
    }

    @Test
    fun nothingNewIsRejected() {
        assertEquals(MemoryRejectReason.EMPTY_RANGE, reason(MemoryIntake.check(input(to = 10), lastRecordId = 10)))
    }

    @Test
    fun backwardsRangeIsRejected() {
        assertEquals(MemoryRejectReason.BAD_RANGE, reason(MemoryIntake.check(input(from = 9, to = 3))))
    }

    @Test
    fun blankManualTextIsRejected() {
        assertEquals(MemoryRejectReason.EMPTY_RANGE, reason(MemoryIntake.check(input(manual = "  "))))
        assertTrue(MemoryIntake.check(input(manual = "一段原文")) is MemoryIntakeResult.Accepted)
    }

    @Test
    fun triggerByCountOrIdle() {
        assertFalse(MemoryTrigger.shouldSummarize(0, 0, 999_999_999))
        assertTrue(MemoryTrigger.shouldSummarize(30, 1000, 1000))
        assertFalse(MemoryTrigger.shouldSummarize(5, 1000, 1000 + 60_000))
        assertTrue(MemoryTrigger.shouldSummarize(5, 1000, 1000 + MemoryTrigger.DEFAULT_IDLE_MILLIS))
    }

    @Test
    fun watermarkOnlyMovesForward() = runBlocking {
        val saved = HashMap<String, MemoryWatermarkEntity>()
        val store = MemoryWatermarkStore({ saved[it] }, { saved[it.sourceKey] = it })
        assertEquals(0L, store.lastRecordId("chat:1"))
        assertTrue(store.advance("chat:1", 10, 200, 1))
        assertFalse(store.advance("chat:1", 8, 150, 2))
        assertFalse(store.advance("chat:1", 10, 200, 3))
        assertEquals(10L, store.lastRecordId("chat:1"))
        assertTrue(store.advance("chat:1", 12, 300, 4))
        assertEquals(12L, store.lastRecordId("chat:1"))
    }
}
