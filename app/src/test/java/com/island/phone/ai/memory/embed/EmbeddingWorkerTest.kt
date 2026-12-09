package com.island.phone.ai.memory.embed

import com.island.phone.data.db.memory.MemoryEmbeddingEntity
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryTaskEntity
import com.island.phone.data.db.memory.MemoryTaskStatus
import com.island.phone.data.db.memory.MemoryTaskType
import com.island.phone.data.db.memory.MemoryType
import com.island.phone.data.db.memory.MemoryVisibility
import com.island.phone.data.db.memory.TimePrecision
import com.island.phone.net.ApiErrorKind
import com.island.phone.net.ApiException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbeddingWorkerTest {

    private fun task(id: Long, memoryId: Long, retryCount: Int = 0, payload: String = EmbeddingTasks.payloadOf(memoryId)) =
        MemoryTaskEntity(
            id = id, taskType = MemoryTaskType.EMBED, payload = payload,
            retryCount = retryCount, createdAt = 0, updatedAt = 0,
        )

    private fun record(id: Long, content: String = "一起去了海边") = MemoryRecordEntity(
        id = id, ownerScope = MemoryOwnerScope.CHARACTER, ownerId = 1L,
        visibility = MemoryVisibility.PRIVATE, sourceApp = "chat", sourceType = "chat",
        recordedAt = 0, updatedAt = 0, timePrecision = TimePrecision.DAY, timezone = "UTC",
        content = content, summary = "", importance = 3, confidence = 0.8,
        memoryType = MemoryType.EVENT, contentHash = "h$id",
    )

    private class FakeStore(
        val tasks: List<MemoryTaskEntity>,
        val records: Map<Long, MemoryRecordEntity>,
    ) : EmbeddingStore {
        val saved = ArrayList<MemoryEmbeddingEntity>()
        val updated = HashMap<Long, MemoryTaskEntity>()
        val deleted = ArrayList<Long>()

        override suspend fun dueTasks(now: Long, limit: Int) =
            tasks.filter { it.status == MemoryTaskStatus.PENDING && it.nextRetryAt <= now }.take(limit)

        override suspend fun record(id: Long) = records[id]
        override suspend fun saveEmbedding(embedding: MemoryEmbeddingEntity) {
            saved.add(embedding)
        }

        override suspend fun updateTask(task: MemoryTaskEntity) {
            updated[task.id] = task
        }

        override suspend fun deleteTask(id: Long) {
            deleted.add(id)
        }
    }

    private class FakeApi(val reply: (List<String>) -> List<FloatArray>) : EmbeddingApi {
        var calls = 0
        var lastTexts: List<String> = emptyList()
        override suspend fun embed(texts: List<String>): List<FloatArray> {
            calls++
            lastTexts = texts
            return reply(texts)
        }
    }

    private val goodApi = { FakeApi { texts -> texts.map { floatArrayOf(1f, 2f) } } }
    private fun settings(dims: Int = 0, maxChars: Int = 0, batch: Int = 0) =
        EmbeddingSettings(modelId = "m1", version = 1, dimensions = dims, maxChars = maxChars, batchSize = batch)

    private fun run(
        store: FakeStore,
        api: FakeApi,
        settings: EmbeddingSettings = settings(),
        policy: EmbeddingRetryPolicy = EmbeddingRetryPolicy(),
        now: Long = 5000L,
    ) = runBlocking { EmbeddingWorker(store, api, settings, policy) { now }.runOnce() }

    @Test
    fun successSavesTheVectorAndFinishesTheTask() {
        val store = FakeStore(listOf(task(1, 10)), mapOf(10L to record(10)))
        val result = run(store, goodApi())
        assertEquals(1, result.done)
        val saved = store.saved.single()
        assertEquals(10L, saved.memoryId)
        assertEquals("m1", saved.modelId)
        assertEquals(2, saved.dimension)
        assertEquals(1, saved.version)
        assertEquals(false, saved.stale)
        assertArrayEquals(floatArrayOf(1f, 2f), VectorCodec.decode(saved.vector), 0f)
        assertEquals(MemoryTaskStatus.DONE, store.updated[1L]!!.status)
    }

    @Test
    fun deletedMemoryClearsTheTaskWithoutCallingTheApi() {
        val store = FakeStore(listOf(task(1, 99)), emptyMap())
        val api = goodApi()
        val result = run(store, api)
        assertEquals(1, result.skipped)
        assertEquals(listOf(1L), store.deleted)
        assertEquals(0, api.calls)
    }

    @Test
    fun retryableFailureWaitsAndTriesAgainWhenAnIntervalIsSet() {
        val store = FakeStore(listOf(task(1, 10)), mapOf(10L to record(10)))
        val api = FakeApi { throw ApiException(ApiErrorKind.NETWORK, null, "断网") }
        val result = run(store, api, policy = EmbeddingRetryPolicy(baseDelayMs = 1000))
        assertEquals(1, result.retryLater)
        val next = store.updated[1L]!!
        assertEquals(MemoryTaskStatus.PENDING, next.status)
        assertEquals(1, next.retryCount)
        assertEquals(6000L, next.nextRetryAt)
        assertEquals("断网", next.errorReason)
        assertTrue(store.saved.isEmpty())
    }

    @Test
    fun withoutAnIntervalTheFailedTaskStaysFailedForAManualRetry() {
        val store = FakeStore(listOf(task(1, 10)), mapOf(10L to record(10)))
        val api = FakeApi { throw ApiException(ApiErrorKind.NETWORK, null, "断网") }
        val result = run(store, api)
        assertEquals(1, result.failed)
        assertEquals(MemoryTaskStatus.FAILED, store.updated[1L]!!.status)
    }

    @Test
    fun problemsThatRetryingCannotFixAreFailedAtOnce() {
        val store = FakeStore(listOf(task(1, 10)), mapOf(10L to record(10)))
        val api = FakeApi { throw ApiException(ApiErrorKind.AUTH, 401, "密钥不对") }
        run(store, api, policy = EmbeddingRetryPolicy(baseDelayMs = 1000))
        assertEquals(MemoryTaskStatus.FAILED, store.updated[1L]!!.status)
    }

    @Test
    fun stopsRetryingAfterTheAllowedTries() {
        val store = FakeStore(listOf(task(1, 10, retryCount = 1)), mapOf(10L to record(10)))
        val api = FakeApi { throw ApiException(ApiErrorKind.TIMEOUT, null, "超时") }
        run(store, api, policy = EmbeddingRetryPolicy(baseDelayMs = 1000, maxTries = 2))
        val next = store.updated[1L]!!
        assertEquals(MemoryTaskStatus.FAILED, next.status)
        assertEquals(2, next.retryCount)
    }

    @Test
    fun emptyZeroOrBrokenVectorsAreNeverSaved() {
        for (bad in listOf(floatArrayOf(), floatArrayOf(0f, 0f), floatArrayOf(1f, Float.NaN))) {
            val store = FakeStore(listOf(task(1, 10)), mapOf(10L to record(10)))
            val result = run(store, FakeApi { listOf(bad) })
            assertEquals(1, result.failed)
            assertTrue(store.saved.isEmpty())
            assertEquals(MemoryTaskStatus.FAILED, store.updated[1L]!!.status)
        }
    }

    @Test
    fun wrongLengthVectorIsNotSaved() {
        val store = FakeStore(listOf(task(1, 10)), mapOf(10L to record(10)))
        val result = run(store, goodApi(), settings = settings(dims = 3))
        assertEquals(1, result.failed)
        assertTrue(store.saved.isEmpty())
    }

    @Test
    fun wrongNumberOfVectorsFailsEveryTaskAndSavesNothing() {
        val store = FakeStore(listOf(task(1, 10)), mapOf(10L to record(10)))
        val result = run(store, FakeApi { emptyList() })
        assertEquals(1, result.failed)
        assertTrue(store.saved.isEmpty())
    }

    @Test
    fun withoutABatchSizeOnlyOneTaskIsSentPerRound() {
        val store = FakeStore(
            listOf(task(1, 10), task(2, 11)),
            mapOf(10L to record(10), 11L to record(11)),
        )
        val api = goodApi()
        val result = run(store, api)
        assertEquals(1, result.done)
        assertEquals(1, api.lastTexts.size)
    }

    @Test
    fun aBatchSizeSendsThatManyInOneRequest() {
        val store = FakeStore(
            listOf(task(1, 10), task(2, 11), task(3, 12)),
            mapOf(10L to record(10), 11L to record(11), 12L to record(12)),
        )
        val api = goodApi()
        val result = run(store, api, settings = settings(batch = 2))
        assertEquals(2, result.done)
        assertEquals(1, api.calls)
        assertEquals(2, api.lastTexts.size)
    }

    @Test
    fun textIsCutToTheLimitTheUserSet() {
        val store = FakeStore(listOf(task(1, 10)), mapOf(10L to record(10, content = "一二三四五")))
        val api = goodApi()
        run(store, api, settings = settings(maxChars = 3))
        assertEquals(listOf("一二三"), api.lastTexts)
    }

    @Test
    fun unreadableTaskIsFailedAndDoesNotStopTheOthers() {
        val store = FakeStore(
            listOf(task(1, 0, payload = "乱码"), task(2, 11)),
            mapOf(11L to record(11)),
        )
        val result = run(store, goodApi(), settings = settings(batch = 2))
        assertEquals(1, result.failed)
        assertEquals(1, result.done)
        assertEquals(MemoryTaskStatus.FAILED, store.updated[1L]!!.status)
    }

    @Test
    fun taskNotDueYetIsLeftAlone() {
        val waiting = task(1, 10).copy(nextRetryAt = 9000L)
        val store = FakeStore(listOf(waiting), mapOf(10L to record(10)))
        val api = goodApi()
        val result = run(store, api, now = 5000L)
        assertEquals(0, result.done)
        assertEquals(0, api.calls)
    }
}
