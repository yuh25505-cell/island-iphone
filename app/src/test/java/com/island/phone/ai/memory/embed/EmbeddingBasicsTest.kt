package com.island.phone.ai.memory.embed

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbeddingBasicsTest {

    @Test
    fun vectorSurvivesEncodeAndDecode() {
        val v = floatArrayOf(0.5f, -1.25f, 3f, 0f)
        assertArrayEquals(v, VectorCodec.decode(VectorCodec.encode(v)), 0f)
        assertEquals(16, VectorCodec.encode(v).size)
    }

    @Test
    fun brokenBytesDecodeToAnEmptyVector() {
        assertEquals(0, VectorCodec.decode(ByteArray(5)).size)
    }

    @Test
    fun onlyCompleteVectorsAreUsable() {
        assertTrue(VectorCodec.isUsable(floatArrayOf(0f, 1f)))
        assertFalse(VectorCodec.isUsable(floatArrayOf()))
        assertFalse(VectorCodec.isUsable(floatArrayOf(0f, 0f)))
        assertFalse(VectorCodec.isUsable(floatArrayOf(1f, Float.NaN)))
        assertFalse(VectorCodec.isUsable(floatArrayOf(1f, Float.POSITIVE_INFINITY)))
    }

    @Test
    fun taskPayloadRoundTrips() {
        assertEquals(123L, EmbeddingTasks.memoryIdOf(EmbeddingTasks.payloadOf(123L)))
        assertNull(EmbeddingTasks.memoryIdOf("乱码"))
        assertNull(EmbeddingTasks.memoryIdOf("{}"))
    }

    @Test
    fun noIntervalMeansNoAutomaticRetry() {
        val policy = EmbeddingRetryPolicy()
        assertFalse(policy.isSet)
        assertNull(policy.delayAfter(1))
        assertNull(EmbeddingRetryPolicy(baseDelayMs = 0).delayAfter(1))
    }

    @Test
    fun waitDoublesEachTimeAndRespectsTheCap() {
        val policy = EmbeddingRetryPolicy(baseDelayMs = 1000)
        assertEquals(1000L, policy.delayAfter(1))
        assertEquals(2000L, policy.delayAfter(2))
        assertEquals(4000L, policy.delayAfter(3))
        val capped = EmbeddingRetryPolicy(baseDelayMs = 1000, maxDelayMs = 3000)
        assertEquals(3000L, capped.delayAfter(3))
    }

    @Test
    fun neverRetriesEarlierThanTheServerAsked() {
        val policy = EmbeddingRetryPolicy(baseDelayMs = 1000)
        assertEquals(5000L, policy.delayAfter(1, serverWaitMs = 5000))
    }

    @Test
    fun stopsAfterTheTriesTheUserAllowed() {
        val policy = EmbeddingRetryPolicy(baseDelayMs = 1000, maxTries = 2)
        assertEquals(1000L, policy.delayAfter(1))
        assertNull(policy.delayAfter(2))
    }

    @Test
    fun hugeAttemptNumbersDoNotOverflow() {
        val policy = EmbeddingRetryPolicy(baseDelayMs = Long.MAX_VALUE)
        assertTrue(policy.delayAfter(500)!! > 0L)
    }
}
