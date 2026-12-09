package com.island.phone.ai.memory.embed

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class EmbeddingDrainTest {

    private fun result(done: Int = 0, later: Int = 0, failed: Int = 0, skipped: Int = 0) =
        EmbeddingRunResult(done, later, failed, skipped)

    private fun drain(vararg rounds: EmbeddingRunResult): Pair<EmbeddingRunResult, Int> {
        var calls = 0
        val total = runBlocking {
            EmbeddingDrain.drain { rounds[minOf(calls++, rounds.size - 1)] }
        }
        return total to calls
    }

    @Test
    fun keepsGoingWhileThereIsProgressAndAddsEverythingUp() {
        val (total, calls) = drain(result(done = 2), result(done = 1, skipped = 1), result())
        assertEquals(3, calls)
        assertEquals(3, total.done)
        assertEquals(1, total.skipped)
    }

    @Test
    fun stopsAtOnceWhenAnythingIsWaitingForARetry() {
        val (total, calls) = drain(result(done = 1), result(done = 1, later = 1), result(done = 5))
        assertEquals(2, calls)
        assertEquals(2, total.done)
        assertEquals(1, total.retryLater)
    }

    @Test
    fun nothingDueMeansOneRoundOnly() {
        val (total, calls) = drain(result())
        assertEquals(1, calls)
        assertEquals(0, total.done)
    }

    @Test
    fun failedTasksCountAsProgressBecauseTheyLeaveTheDueList() {
        val (total, calls) = drain(result(failed = 2), result())
        assertEquals(2, calls)
        assertEquals(2, total.failed)
    }
}
