package com.island.phone.ai.memory.write

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.island.phone.ai.memory.embed.EmbeddingTasks
import com.island.phone.ai.memory.input.MemoryInput
import com.island.phone.ai.memory.merge.MemoryFingerprint
import com.island.phone.ai.memory.merge.MemoryListCodec
import com.island.phone.ai.memory.summarize.MemoryTaskPayload
import com.island.phone.ai.parse.MemoryCandidate
import com.island.phone.ai.parse.MemoryEventTime
import com.island.phone.ai.parse.PersonRef
import com.island.phone.data.db.DB_NAME
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryStatus
import com.island.phone.data.db.memory.MemoryTaskEntity
import com.island.phone.data.db.memory.MemoryTaskStatus
import com.island.phone.data.db.memory.MemoryTaskType
import com.island.phone.data.db.memory.MemoryType
import com.island.phone.data.db.memory.MemoryVisibility
import com.island.phone.data.db.memory.TimePrecision
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset

// 落库事务的测试：用真实的数据库跑一遍「候选 → 记忆」，看记忆、来源、关联、向量任务、水位、回执对不对，失败时有没有整体撤回。
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MemoryWriterTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var opened: IslandDatabase? = null

    @After
    fun cleanup() {
        opened?.close()
        context.deleteDatabase(DB_NAME)
    }

    private fun open(): IslandDatabase {
        val db = IslandDatabase.build(context)
        opened = db
        db.openHelper.writableDatabase
        return db
    }

    private fun input(from: Long = 1, to: Long = 20, manual: String? = null) = MemoryInput(
        sourceApp = "chat", scene = "chat", taskKey = "chat_summary",
        ownerScope = MemoryOwnerScope.CHARACTER, ownerId = 1L, sourceKey = "chat:1",
        fromRecordId = from, toRecordId = to, startTime = 1_000L, endTime = 2_000L, manualText = manual,
    )

    private fun candidate(
        content: String,
        type: String = "event",
        start: String = "2025-03-04",
        topics: List<String> = emptyList(),
        uncertainties: List<String> = emptyList(),
    ) = MemoryCandidate(
        memoryType = type,
        content = content,
        feeling = null,
        eventTime = MemoryEventTime(start = start, end = null, precision = "day", basis = "用户原话"),
        people = listOf(PersonRef("TA", "char:1")),
        importance = 3,
        confidence = 0.8,
        confidenceGuessed = false,
        isCommitment = false,
        commitment = null,
        topics = topics,
        uncertainties = uncertainties,
    )

    private fun queue(db: IslandDatabase, input: MemoryInput, vararg items: MemoryCandidate): Long = runBlocking {
        db.memoryAuxDao().insertTask(
            MemoryTaskEntity(
                taskType = MemoryTaskType.SUMMARIZE,
                payload = MemoryTaskPayload.forCandidates(input, items.toList(), false),
                createdAt = 0,
                updatedAt = 0,
            ),
        )
    }

    private fun writer(db: IslandDatabase, before: suspend () -> Unit = {}, onKick: () -> Unit = {}) =
        MemoryWriter(db, clock = { 5_000L }, zone = { ZoneOffset.UTC }, afterCommit = onKick, beforeCommit = before)

    private fun scalar(db: IslandDatabase, sql: String): String =
        db.openHelper.readableDatabase.query(sql).use {
            it.moveToFirst()
            it.getString(0) ?: ""
        }

    private fun embedTasks(db: IslandDatabase) = runBlocking {
        db.memoryAuxDao().dueTasksOfType(MemoryTaskType.EMBED, MemoryTaskStatus.PENDING, Long.MAX_VALUE, 10)
    }

    @Test
    fun aNewMemoryIsWrittenWithEverythingItNeeds() {
        val db = open()
        var kicks = 0
        val taskId = queue(db, input(), candidate("一起去了海边看日出"))
        val out = runBlocking { writer(db, onKick = { kicks++ }).write(taskId) } as WriteOutcome.Written
        assertEquals(1, out.receipt.added)

        val record = runBlocking { db.memoryDao().recordById(1) }!!
        assertEquals("一起去了海边看日出", record.content)
        assertEquals(1L, record.ownerId)
        assertEquals(MemoryStatus.ACTIVE, record.status)
        assertEquals(TimePrecision.DAY, record.timePrecision)
        assertEquals("用户原话", record.timeBasis)
        assertEquals("[\"char:1\"]", record.peopleIds)
        assertEquals(1, runBlocking { db.memoryDao().sourcesOf(1) }.size)
        assertEquals("1", scalar(db, "SELECT COUNT(*) FROM memory_fts"))

        val embeds = embedTasks(db)
        assertEquals(1, embeds.size)
        assertEquals(1L, EmbeddingTasks.memoryIdOf(embeds[0].payload))

        assertEquals(20L, runBlocking { db.memoryAuxDao().watermarkOf("chat:1") }!!.lastRecordId)
        val task = runBlocking { db.memoryAuxDao().taskById(taskId) }!!
        assertEquals(MemoryTaskStatus.DONE, task.status)
        assertEquals(1, MemoryReceipt.fromPayload(task.payload)!!.added)
        assertEquals(1, kicks)
    }

    @Test
    fun theSameThingTwiceOnlyAddsASource() {
        val db = open()
        val first = queue(db, input(1, 20), candidate("一起去了海边看日出"))
        val second = queue(db, input(21, 40), candidate("一起去了海边，看日出。"))
        runBlocking { writer(db).write(first) }
        val out = runBlocking { writer(db).write(second) } as WriteOutcome.Written
        assertEquals(0, out.receipt.added)
        assertEquals(1, out.receipt.merged)
        assertEquals("1", scalar(db, "SELECT COUNT(*) FROM memory_records"))
        assertEquals(2, runBlocking { db.memoryDao().sourcesOf(1) }.size)
        assertEquals(40L, runBlocking { db.memoryAuxDao().watermarkOf("chat:1") }!!.lastRecordId)
    }

    @Test
    fun aNewerStateReplacesTheOldOneButKeepsIt() {
        val db = open()
        val first = queue(db, input(1, 20), candidate("住在上海", type = "state", start = "2024-01-01", topics = listOf("住址")))
        val second = queue(db, input(21, 40), candidate("搬到了北京", type = "state", start = "2025-06-01", topics = listOf("住址")))
        runBlocking { writer(db).write(first) }
        val out = runBlocking { writer(db).write(second) } as WriteOutcome.Written
        assertEquals(1, out.receipt.added)
        assertEquals(1, out.receipt.updated)

        val dao = db.memoryDao()
        val old = runBlocking { dao.recordById(1) }!!
        val fresh = runBlocking { dao.recordById(2) }!!
        assertEquals(MemoryStatus.SUPERSEDED, old.status)
        assertEquals(2, old.version)
        assertEquals(1L, fresh.supersedesId)
        assertNotNull(fresh.validFrom)
        assertEquals(fresh.validFrom, old.validTo)
        assertEquals("[2]", old.relatedMemoryIds)
        assertEquals(1, runBlocking { dao.linksOf(1) }.size)
        assertEquals(1, runBlocking { dao.versionsOf(1) }.size)
    }

    @Test
    fun unsureMemoriesAreMarkedPendingAndKeepWhy() {
        val db = open()
        val taskId = queue(db, input(), candidate("去了海边", uncertainties = listOf("日期不确定")))
        val out = runBlocking { writer(db).write(taskId) } as WriteOutcome.Written
        assertEquals(1, out.receipt.pending)
        val record = runBlocking { db.memoryDao().recordById(1) }!!
        assertEquals(MemoryStatus.PENDING, record.status)
        assertEquals("日期不确定", record.uncertainty)
    }

    @Test
    fun aFailureAnywhereRollsEverythingBackAndCanBeRetried() {
        val db = open()
        val taskId = queue(db, input(), candidate("一起去了海边看日出"))
        val boom = runBlocking { writer(db, before = { throw IllegalStateException("boom") }).write(taskId) }
        assertTrue(boom is WriteOutcome.Failed)
        assertEquals("0", scalar(db, "SELECT COUNT(*) FROM memory_records"))
        assertEquals("0", scalar(db, "SELECT COUNT(*) FROM memory_sources"))
        assertEquals("0", scalar(db, "SELECT COUNT(*) FROM memory_fts"))
        assertNull(runBlocking { db.memoryAuxDao().watermarkOf("chat:1") })
        assertTrue(embedTasks(db).isEmpty())

        val task = runBlocking { db.memoryAuxDao().taskById(taskId) }!!
        assertEquals(MemoryTaskStatus.FAILED, task.status)
        assertTrue(task.errorReason!!.contains("boom"))
        assertEquals(MemoryTaskPayload.STAGE_CANDIDATES, MemoryTaskPayload.stageOf(task.payload))

        val retry = runBlocking { writer(db).write(taskId) }
        assertTrue(retry is WriteOutcome.Written)
        assertEquals("1", scalar(db, "SELECT COUNT(*) FROM memory_records"))
    }

    private fun existing(edited: Boolean) = MemoryRecordEntity(
        ownerScope = MemoryOwnerScope.CHARACTER, ownerId = 1L, visibility = MemoryVisibility.PRIVATE,
        sourceApp = "chat", sourceType = "chat",
        eventTimeStart = Instant.parse("2025-03-04T00:00:00Z").toEpochMilli(),
        recordedAt = 1, updatedAt = 1, timePrecision = TimePrecision.DAY, timezone = "UTC",
        content = "一起去了海边看日出", summary = "一起去了海边看日出",
        peopleIds = MemoryListCodec.encode(listOf("char:1")),
        importance = 1, confidence = 0.5, memoryType = MemoryType.EVENT,
        contentHash = MemoryFingerprint.hash("一起去了海边看日出"), editedByUser = edited,
    )

    @Test
    fun aMemoryTheUserEditedIsNotOverwrittenByMerging() {
        val db = open()
        runBlocking { db.memoryDao().insertRecordWithIndex(existing(edited = true)) }
        val taskId = queue(db, input(), candidate("一起去了海边看日出，还吃了冰淇淋"))
        val out = runBlocking { writer(db).write(taskId) } as WriteOutcome.Written
        assertEquals(1, out.receipt.merged)
        assertEquals(0, out.receipt.added)

        val record = runBlocking { db.memoryDao().recordById(1) }!!
        assertEquals("一起去了海边看日出", record.content)
        assertEquals(1, record.importance)
        assertEquals(1, record.version)
        assertTrue(runBlocking { db.memoryDao().versionsOf(1) }.isEmpty())
        assertEquals(1, runBlocking { db.memoryDao().sourcesOf(1) }.size)
    }

    @Test
    fun aMemoryTheUserDidNotEditGrowsAndKeepsItsOldVersion() {
        val db = open()
        runBlocking { db.memoryDao().insertRecordWithIndex(existing(edited = false)) }
        val taskId = queue(db, input(), candidate("一起去了海边看日出，还吃了冰淇淋"))
        runBlocking { writer(db).write(taskId) }

        val record = runBlocking { db.memoryDao().recordById(1) }!!
        assertEquals("一起去了海边看日出，还吃了冰淇淋", record.content)
        assertEquals(2, record.version)
        assertEquals(3, record.importance)
        assertEquals(1, runBlocking { db.memoryDao().versionsOf(1) }.size)
        val embeds = embedTasks(db)
        assertEquals(1, embeds.size)
        assertEquals(1L, EmbeddingTasks.memoryIdOf(embeds[0].payload))
    }

    @Test
    fun writeAllPendingOnlyTouchesCandidateTasks() {
        val db = open()
        val retryTask = runBlocking {
            db.memoryAuxDao().insertTask(
                MemoryTaskEntity(
                    taskType = MemoryTaskType.SUMMARIZE,
                    payload = MemoryTaskPayload.forRetry(input(), null),
                    createdAt = 0,
                    updatedAt = 0,
                ),
            )
        }
        queue(db, input(), candidate("一起去了海边看日出"))
        val outcomes = runBlocking { writer(db).writeAllPending() }
        assertEquals(1, outcomes.size)
        assertEquals(MemoryTaskStatus.PENDING, runBlocking { db.memoryAuxDao().taskById(retryTask) }!!.status)
    }

    @Test
    fun manualTextDoesNotMoveTheWatermark() {
        val db = open()
        val taskId = queue(db, input(0, 0, manual = "我们昨天去了海边"), candidate("去了海边"))
        val out = runBlocking { writer(db).write(taskId) }
        assertTrue(out is WriteOutcome.Written)
        assertNull(runBlocking { db.memoryAuxDao().watermarkOf("chat:1") })
    }

    @Test
    fun otherKindsOfTaskAreLeftAlone() {
        val db = open()
        val embedId = runBlocking { EmbeddingTasks.enqueue(db.memoryAuxDao(), 1, 0) }
        val out = runBlocking { writer(db).write(embedId) }
        assertTrue(out is WriteOutcome.NotApplicable)
        assertEquals(MemoryTaskStatus.PENDING, runBlocking { db.memoryAuxDao().taskById(embedId) }!!.status)
    }
}
