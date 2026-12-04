package com.island.phone.net

import com.island.phone.ai.parse.FailReason
import com.island.phone.ai.parse.ParseOutcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyGuardTest {

    private val base = ApiConfig(ApiFormat.OPENAI, "https://x", "k", "m")
    private val shaped = ChatRequest(messages = emptyList(), structure = OutputStructures.CHAT_MESSAGES)
    private val plain = ChatRequest(messages = emptyList())

    // 按顺序给出每一次的回复；字符串是模型回复，异常会被抛出
    private class Script(private val steps: List<Any>) {
        val tiers = mutableListOf<FormatTier>()
        fun send(config: ApiConfig, request: ChatRequest): Flow<ChatEvent> {
            val step = steps[tiers.size.coerceAtMost(steps.size - 1)]
            tiers.add(config.activeTier(request))
            return flow {
                if (step is ApiException) throw step
                emit(ChatEvent.Delta(step as String))
                emit(ChatEvent.Done(null))
            }
        }
    }

    private val parse: (String) -> ParseOutcome<String> = { s ->
        if (s.contains("ok")) ParseOutcome.Ok(s) else ParseOutcome.Failed(FailReason.UNPARSEABLE)
    }

    private fun empty() = ApiException(ApiErrorKind.EMPTY, null, "empty")

    @Test
    fun firstTrySuccessNeedsNoRetry() = runBlocking {
        val script = Script(listOf("ok"))
        val guard = ReplyGuard(script::send, { true })
        val result = guard.generate(base, plain, parse)
        assertTrue(result is GuardedResult.Success)
        assertEquals(0, result.record.retries)
        assertEquals(1, script.tiers.size)
    }

    @Test
    fun emptyReplyIsRetriedOnceWhenAutoRetryIsOn() = runBlocking {
        val script = Script(listOf(empty(), "ok"))
        val guard = ReplyGuard(script::send, { true })
        val result = guard.generate(base, plain, parse)
        assertTrue(result is GuardedResult.Success)
        assertEquals(1, result.record.retries)
        assertEquals(false, result.record.downgraded)
    }

    @Test
    fun nothingIsRetriedWhenAutoRetryIsOff() = runBlocking {
        val script = Script(listOf(empty(), "ok"))
        val guard = ReplyGuard(script::send, { false })
        val result = guard.generate(base, plain, parse)
        assertTrue(result is GuardedResult.Failed)
        assertEquals(FailReason.EMPTY, (result as GuardedResult.Failed).reason)
        assertEquals(1, script.tiers.size)
    }

    @Test
    fun structuredFallsBackOneTierAndRemembersIt() = runBlocking {
        val script = Script(listOf("bad", "bad", "ok"))
        var remembered: FormatTier? = null
        val guard = ReplyGuard(script::send, { true }, { _, tier -> remembered = tier })
        val result = guard.generate(base.copy(formatTier = FormatTier.STRUCTURED), shaped, parse)
        assertTrue(result is GuardedResult.Success)
        assertEquals(true, result.record.downgraded)
        assertEquals(FormatTier.JSON_MODE, result.record.tier)
        assertEquals(
            listOf(FormatTier.STRUCTURED, FormatTier.STRUCTURED, FormatTier.JSON_MODE),
            script.tiers,
        )
        assertEquals(FormatTier.JSON_MODE, remembered)
    }

    @Test
    fun plainTierGivesUpAfterOneRetry() = runBlocking {
        val script = Script(listOf("bad"))
        val guard = ReplyGuard(script::send, { true })
        val result = guard.generate(base, plain, parse)
        assertTrue(result is GuardedResult.Failed)
        assertEquals(2, script.tiers.size)
    }

    @Test
    fun networkProblemsAreNotRetriedHere() = runBlocking {
        val script = Script(listOf(ApiException(ApiErrorKind.AUTH, 401, "no")))
        val guard = ReplyGuard(script::send, { true })
        val result = guard.generate(base, plain, parse)
        assertTrue(result is GuardedResult.Failed)
        assertNull((result as GuardedResult.Failed).reason)
        assertEquals(1, script.tiers.size)
    }
}
