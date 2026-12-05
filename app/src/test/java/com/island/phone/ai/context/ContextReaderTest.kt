package com.island.phone.ai.context

import com.island.phone.ai.context.modules.ContextData
import com.island.phone.ai.context.modules.ContextEnv
import com.island.phone.ai.context.modules.ContextModule
import com.island.phone.ai.context.modules.DriveSource
import com.island.phone.ai.prompt.DriveKind
import com.island.phone.data.db.MessageEntity
import com.island.phone.data.db.MessageKind
import com.island.phone.data.db.SenderType
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.character.PersonaEntity
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextReaderTest {
    private val now = 1_000_000_000_000L
    private val hour = 3_600_000L

    private class FakeData(val messages: List<MessageEntity>) : ContextData {
        private val character = CharacterEntity(
            id = 1, name = "阿远", persona = "{{char}}是个嘴硬心软的人，对{{user}}很好",
            relationship = "多年好友", createdAt = 0, updatedAt = 0,
        )
        private val persona = PersonaEntity(id = 2, name = "小周", body = "普通上班族", isCurrent = true, createdAt = 0, updatedAt = 0)

        override suspend fun character(id: Long) = if (id == 1L) character else null
        override suspend fun boundRoleNames(npcId: Long) = emptyList<String>()
        override suspend fun persona(id: Long?) = if (id == null || id == 2L) persona else null
        override suspend fun recentMessages(charId: Long, limit: Int) = messages.takeLast(limit)
        override suspend fun lastMessage(charId: Long) = messages.lastOrNull()
    }

    private fun msg(id: Long, sender: Int, kind: Int, content: String, at: Long) =
        MessageEntity(id = id, charId = 1, sessionId = 1, senderType = sender, kind = kind, content = content, createdAt = at)

    private val sample = listOf(
        msg(1, SenderType.USER, MessageKind.TEXT, "到家了", now - 3 * hour),
        msg(2, SenderType.CHAR, MessageKind.TEXT, "[23:40] 路上顺利吗", now - 3 * hour + 1000),
        msg(3, SenderType.SYSTEM, MessageKind.TEXT, "系统提示", now - 3 * hour + 2000),
        msg(4, SenderType.CHAR, MessageKind.STICKER, "举手", now - 2 * hour),
    )

    private fun reader(
        messages: List<MessageEntity> = sample,
        extra: List<ContextModule> = emptyList(),
        drive: DriveSource = com.island.phone.ai.context.modules.NoDriveSource,
    ) = ContextReader(
        data = FakeData(messages),
        modules = ContextReaders.modules(drive = drive, zone = { ZoneOffset.UTC }) + extra,
        clock = { now },
    )

    private fun read(
        scene: String,
        task: String,
        recent: Boolean = true,
        memory: Boolean = true,
        r: ContextReader = reader(),
    ): ContextReadResult = runBlocking {
        r.read(
            ContextReadRequest(
                appId = scene, sceneId = scene, taskType = task,
                characterId = 1, userPersonaId = 2,
                includeRecentContext = recent, includeSummaryMemory = memory,
                includeVectorMemory = memory, includeAppData = memory,
            ),
        )
    }

    private fun kinds(r: ContextReadResult) = r.blocks.map { it.kind }.toSet()

    @Test
    fun chatSceneReadsProfilesTimeAndRecentChat() {
        val r = read("chat", "private")
        assertTrue(r.find(ContextBlockKind.CHARACTER)!!.isUsable)
        assertTrue(r.find(ContextBlockKind.USER_PERSONA)!!.isUsable)
        assertTrue(r.find(ContextBlockKind.RECENT_CONTEXT)!!.isUsable)
        assertTrue(r.find(ContextBlockKind.TIME_AND_LAST_TALK)!!.isUsable)
        assertFalse(ContextBlockKind.WORD_COUNT in kinds(r))
        assertFalse(ContextBlockKind.SUMMARY_SUPPLEMENT in kinds(r))
    }

    @Test
    fun threeScenesGiveThreeDifferentBlockLists() {
        val chat = kinds(read("chat", "private"))
        val meet = kinds(read("meet", "encounter"))
        val summary = kinds(read("memory_summary", "chat_summary"))
        assertNotEquals(chat, meet)
        assertNotEquals(chat, summary)
        assertNotEquals(meet, summary)
        assertTrue(ContextBlockKind.WORD_COUNT in meet)
    }

    @Test
    fun memorySummaryOnlyGetsTheBlocksItNeeds() {
        val k = kinds(read("memory_summary", "chat_summary"))
        assertEquals(
            setOf(
                ContextBlockKind.WORLDBOOK_HIGHEST,
                ContextBlockKind.CHARACTER,
                ContextBlockKind.USER_PERSONA,
                ContextBlockKind.RECENT_CONTEXT,
                ContextBlockKind.SUMMARY_SUPPLEMENT,
            ),
            k,
        )
    }

    @Test
    fun theaterReadsNoMemoryChatOrState() {
        val k = kinds(read("dream", "dream_theater"))
        assertFalse(ContextBlockKind.SUMMARY_MEMORY in k)
        assertFalse(ContextBlockKind.VECTOR_MEMORY in k)
        assertFalse(ContextBlockKind.RECENT_CONTEXT in k)
        assertFalse(ContextBlockKind.APP_DATA in k)
        assertFalse(ContextBlockKind.TIME_AND_LAST_TALK in k)
        assertTrue(ContextBlockKind.CHARACTER in k)
    }

    @Test
    fun switchedOffBlocksStayInTheResultWithAReason() {
        val r = read("chat", "private", recent = false, memory = false)
        assertEquals(SkipReason.SWITCHED_OFF, r.find(ContextBlockKind.RECENT_CONTEXT)!!.skipReason)
        assertEquals(SkipReason.SWITCHED_OFF, r.find(ContextBlockKind.SUMMARY_MEMORY)!!.skipReason)
        assertEquals(SkipReason.SWITCHED_OFF, r.find(ContextBlockKind.VECTOR_MEMORY)!!.skipReason)
        assertEquals(SkipReason.SWITCHED_OFF, r.find(ContextBlockKind.APP_DATA)!!.skipReason)
    }

    @Test
    fun unfinishedModulesGiveSkippedBlocksNotEmptyTitles() {
        val r = read("chat", "private")
        val wb = r.find(ContextBlockKind.WORLDBOOK_MIDDLE)!!
        assertFalse(wb.isUsable)
        assertEquals(SkipReason.EMPTY, wb.skipReason)
        assertTrue(r.usable.all { it.text.isNotBlank() })
        assertTrue(r.skipped.all { it.text.isEmpty() })
    }

    @Test
    fun namesAreReplacedInsideBlocks() {
        val text = read("chat", "private").find(ContextBlockKind.CHARACTER)!!.text
        assertTrue(text.contains("阿远是个嘴硬心软的人，对小周很好"))
        assertFalse(text.contains("{{"))
    }

    @Test
    fun recentChatCarriesSpeakerOnEveryLineAndCleansCharacterTimeMarks() {
        val text = read("chat", "private").find(ContextBlockKind.RECENT_CONTEXT)!!.text
        val lines = text.split("\n")
        assertEquals(3, lines.size)
        assertEquals("""{"from":"小周","text":"到家了"}""", lines[0])
        assertTrue(lines[1].startsWith("""{"from":"阿远","text":"""))
        assertFalse(lines[1].contains("23:40"))
        assertEquals("""{"from":"阿远","type":"emoji","name":"举手"}""", lines[2])
    }

    @Test
    fun quotesInsideMessagesAreEscaped() {
        val m = listOf(msg(1, SenderType.USER, MessageKind.TEXT, "他说\"好\"\n然后走了", now))
        val text = read("chat", "private", r = reader(m)).find(ContextBlockKind.RECENT_CONTEXT)!!.text
        assertEquals("""{"from":"小周","text":"他说\"好\"\n然后走了"}""", text)
    }

    @Test
    fun timeBlockSaysHowLongSinceTheLastTalk() {
        val text = read("chat", "private").find(ContextBlockKind.TIME_AND_LAST_TALK)!!.text
        assertTrue(text.startsWith("阿远那里：2001-09-09"))
        assertTrue(text.contains("上次聊天：2小时前，最后一条是阿远发的：（表情包）"))
    }

    @Test
    fun withNoMessagesTheTimeBlockHasNoLastTalkLine() {
        val text = read("chat", "private", r = reader(emptyList())).find(ContextBlockKind.TIME_AND_LAST_TALK)!!.text
        assertFalse(text.contains("上次聊天"))
        assertNull(read("chat", "private", r = reader(emptyList())).find(ContextBlockKind.RECENT_CONTEXT)?.takeIf { it.isUsable })
    }

    @Test
    fun innerDriveIsOffByDefaultAndTurnsIntoWordsWhenOn() {
        val off = read("chat", "private").find(ContextBlockKind.INNER_DRIVE)!!
        assertEquals(SkipReason.SWITCHED_OFF, off.skipReason)

        val on = object : DriveSource {
            override suspend fun enabled(characterId: Long) = true
            override suspend fun values(characterId: Long) = mapOf(DriveKind.ATTACHMENT to 85, DriveKind.FATIGUE to 10)
            override suspend fun thoughts(characterId: Long) = listOf("想去海边")
        }
        val text = read("chat", "private", r = reader(drive = on)).find(ContextBlockKind.INNER_DRIVE)!!.text
        assertTrue(text.contains("依恋：很高"))
        assertTrue(text.contains("疲劳：很低"))
        assertFalse(text.contains("85"))
    }

    @Test
    fun aBrokenModuleOnlyLosesItsOwnBlock() {
        val broken = object : ContextModule {
            override val kind = ContextBlockKind.APP_DATA
            override suspend fun read(request: ContextReadRequest, env: ContextEnv): List<ContextBlock> =
                throw IllegalStateException("坏了")
        }
        val r = read("chat", "private", r = reader(extra = listOf(broken)))
        val failed = r.ofKind(ContextBlockKind.APP_DATA).firstOrNull { it.skipReason == SkipReason.FAILED }
        assertNotNull(failed)
        assertEquals("坏了", failed!!.skipDetail)
        assertTrue(r.find(ContextBlockKind.CHARACTER)!!.isUsable)
    }

    @Test
    fun meetHistoryAndRangeReadsAreHonestlySkipped() {
        val meet = read("meet", "encounter").find(ContextBlockKind.RECENT_CONTEXT)!!
        assertFalse(meet.isUsable)
        val ranged = runBlocking {
            reader().read(
                ContextReadRequest(
                    appId = "chat", sceneId = "memory_summary", taskType = "chat_summary",
                    characterId = 1, userPersonaId = 2, includeRecentContext = true,
                    sourceRange = SourceRange(startRecordId = 1, endRecordId = 9),
                ),
            )
        }
        assertEquals(SkipReason.FAILED, ranged.find(ContextBlockKind.RECENT_CONTEXT)!!.skipReason)
    }
}
