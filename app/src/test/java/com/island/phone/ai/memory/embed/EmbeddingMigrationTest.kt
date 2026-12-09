package com.island.phone.ai.memory.embed

import com.island.phone.data.db.memory.MemoryEmbeddingEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbeddingMigrationTest {

    private class FakeStore : MigrationStore {
        val alive = mutableListOf<Long>()
        val vectors = mutableListOf<MemoryEmbeddingEntity>()
        val queued = mutableListOf<Long>()
        private var nextId = 1L

        fun addVector(memoryId: Long, model: String, v: FloatArray) {
            vectors.add(MemoryEmbeddingEntity(nextId++, memoryId, model, v.size, 1, VectorCodec.encode(v), 1L, false))
        }

        override suspend fun aliveCount() = alive.size
        override suspend fun freshCount(modelId: String) = vectors.count { it.modelId == modelId && !it.stale }
        override suspend fun idsWithoutVector(modelId: String, afterId: Long, limit: Int) =
            alive.filter { id -> id > afterId && vectors.none { it.memoryId == id && it.modelId == modelId } }.sorted().take(limit)
        override suspend fun enqueue(memoryId: Long, now: Long) { queued.add(memoryId) }
        override suspend fun pendingTaskCount() = queued.size
        override suspend fun failedTaskCount() = 0
        override suspend fun deleteEmbeddingTasks() { queued.clear() }
        override suspend fun deleteVectorsOfModel(modelId: String) { vectors.removeAll { it.modelId == modelId } }
        override suspend fun deleteVectorsExcept(modelId: String) { vectors.removeAll { it.modelId != modelId } }
        override suspend fun sampleIds(modelId: String, limit: Int) =
            vectors.filter { it.modelId == modelId }.map { it.memoryId }.sorted().take(limit)
        override suspend fun embeddingsOf(memoryId: Long) = vectors.filter { it.memoryId == memoryId }
        override suspend fun embeddingBatch(modelId: String, afterId: Long, limit: Int) =
            vectors.filter { it.modelId == modelId && it.id > afterId }.sortedBy { it.id }.take(limit)
    }

    private class FakeState : MigrationStateStore {
        var state: MigrationState? = null
        override suspend fun migrationState() = state
        override suspend fun saveMigrationState(state: MigrationState?) { this.state = state }
    }

    private fun setup(): Triple<FakeStore, FakeState, EmbeddingMigration> {
        val store = FakeStore()
        val state = FakeState()
        store.alive.addAll(listOf(1L, 2L, 3L))
        store.addVector(1, "old", floatArrayOf(1f, 0f))
        store.addVector(2, "old", floatArrayOf(0.9f, 0.1f))
        store.addVector(3, "old", floatArrayOf(0f, 1f))
        return Triple(store, state, EmbeddingMigration(store, state, { 5L }))
    }

    @Test
    fun startQueuesOnlyMissingAndRefusesAnotherTarget() = runBlocking {
        val (store, state, migration) = setup()
        store.addVector(1, "new", floatArrayOf(1f, 0f))
        val r = migration.start("new")
        assertTrue(r.ok)
        assertEquals(listOf(2L, 3L), store.queued)
        assertNotNull(state.state)
        assertFalse(migration.start("other").ok)
        assertEquals(2, migration.start("new").queued)
    }

    @Test
    fun cancelKeepsOldVectorsAndDropsNew() = runBlocking {
        val (store, state, migration) = setup()
        store.addVector(1, "new", floatArrayOf(1f, 0f))
        migration.start("new")
        migration.cancel()
        assertNull(state.state)
        assertTrue(store.queued.isEmpty())
        assertEquals(3, store.freshCount("old"))
        assertEquals(0, store.freshCount("new"))
    }

    @Test
    fun confirmOnlyAfterFinished() = runBlocking {
        val (store, state, migration) = setup()
        migration.start("new")
        assertFalse(migration.confirmSwitch())
        store.addVector(1, "new", floatArrayOf(1f, 0f))
        store.addVector(2, "new", floatArrayOf(0.9f, 0.1f))
        store.addVector(3, "new", floatArrayOf(0f, 1f))
        store.queued.clear()
        assertTrue(migration.progress()!!.finished)
        assertTrue(migration.confirmSwitch())
        assertNull(state.state)
        assertEquals(0, store.freshCount("old"))
        assertEquals(3, store.freshCount("new"))
    }

    @Test
    fun pauseAndResumeKeepTarget() = runBlocking {
        val (_, state, migration) = setup()
        migration.start("new")
        migration.pause()
        assertTrue(state.state!!.paused)
        migration.resume()
        assertFalse(state.state!!.paused)
        assertEquals("new", state.state!!.targetModelId)
    }

    @Test
    fun sampleOverlapIsFullWhenModelsAgree() = runBlocking {
        val (store, _, migration) = setup()
        migration.start("new")
        store.addVector(1, "new", floatArrayOf(1f, 0f))
        store.addVector(2, "new", floatArrayOf(0.9f, 0.1f))
        store.addVector(3, "new", floatArrayOf(0f, 1f))
        val s = migration.sample(sampleSize = 3, topK = 1)!!
        assertEquals(3, s.compared)
        assertEquals(1.0, s.averageOverlap!!, 1e-9)
    }
}
