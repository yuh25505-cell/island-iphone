package com.island.phone.ai.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextStructureTest {

    @Test
    fun requestSwitchesAreOffByDefault() {
        val r = ContextReadRequest(appId = "chat", sceneId = "chat", taskType = "private")
        assertFalse(r.includeRecentContext)
        assertFalse(r.includeSummaryMemory)
        assertFalse(r.includeVectorMemory)
        assertFalse(r.includeAppData)
        assertEquals("", r.memoryQuery)
        assertNull(r.sourceRange)
    }

    @Test
    fun differentAppsUseTheSameRequestShape() {
        val chat = ContextReadRequest(
            appId = "chat", sceneId = "chat", taskType = "private",
            characterId = 1, userPersonaId = 2,
            includeRecentContext = true, includeSummaryMemory = true, includeVectorMemory = true,
            memoryQuery = "海边", sourceRange = SourceRange(recentCount = 30),
        )
        val calendar = ContextReadRequest(
            appId = "calendar", sceneId = "calendar", taskType = "day_plan",
            characterId = 1, includeAppData = true,
        )
        val summary = ContextReadRequest(
            appId = "chat", sceneId = "memory_summary", taskType = "chat_summary",
            characterId = 1, sourceRange = SourceRange(startRecordId = 100, endRecordId = 160),
        )
        assertEquals(ContextReadRequest::class, chat::class)
        assertEquals(ContextReadRequest::class, calendar::class)
        assertEquals(ContextReadRequest::class, summary::class)
    }

    @Test
    fun settingsOwnerFollowsTheGroupThenTheCharacter() {
        val privateChat = ContextReadRequest(appId = "chat", sceneId = "chat", taskType = "private", characterId = 7, userPersonaId = 9)
        assertEquals(SettingsOwner.character(7), privateChat.settingsOwner)

        val groupChat = ContextReadRequest(appId = "chat", sceneId = "chat", taskType = "group", characterId = 7, groupId = 3)
        assertEquals(SettingsOwner.group(3), groupChat.settingsOwner)
    }

    @Test
    fun personaIsNeverUsedAsSettingsOwner() {
        val onlyPersona = ContextReadRequest(appId = "chat", sceneId = "chat", taskType = "private", userPersonaId = 9)
        assertNull(onlyPersona.settingsOwner)
        assertEquals(setOf(SettingsOwnerType.CHARACTER, SettingsOwnerType.GROUP), SettingsOwnerType.values().toSet())
    }

    @Test
    fun everyRequestGetsItsOwnId() {
        val a = ContextReadRequest(appId = "chat", sceneId = "chat", taskType = "private")
        val b = ContextReadRequest(appId = "chat", sceneId = "chat", taskType = "private")
        assertNotEquals(a.requestId, b.requestId)
    }

    @Test
    fun blankTextBecomesASkippedBlock() {
        val b = ContextBlock.of(ContextBlockKind.CHARACTER, "   ", source = "characters", readAt = 10L)
        assertFalse(b.isUsable)
        assertEquals(SkipReason.EMPTY, b.skipReason)
        assertEquals("", b.text)
    }

    @Test
    fun skippedBlockKeepsItsReason() {
        val b = ContextBlock.skipped(ContextBlockKind.VECTOR_MEMORY, SkipReason.NOT_ALLOWED, detail = "没有授权")
        assertFalse(b.isUsable)
        assertEquals(SkipReason.NOT_ALLOWED, b.skipReason)
        assertEquals("没有授权", b.skipDetail)
    }

    @Test
    fun resultSplitsUsableAndSkipped() {
        val receipt = RecallReceipt(
            requestId = "r1",
            items = listOf(RecallItem(memoryId = 5, rank = 1, score = 0.9, selected = true)),
            createdAt = 20L,
        )
        val result = ContextReadResult(
            requestId = "r1",
            readAt = 20L,
            blocks = listOf(
                ContextBlock.of(ContextBlockKind.CHARACTER, "林澄，二十六岁", "characters", 20L, ownerCharacterId = 1),
                ContextBlock.skipped(ContextBlockKind.SUMMARY_MEMORY, SkipReason.SWITCHED_OFF),
                ContextBlock.of(ContextBlockKind.VECTOR_MEMORY, "去年一起看过海", "memory_records", 20L, ownerCharacterId = 1, receipt = receipt),
                ContextBlock.of(ContextBlockKind.APP_DATA, "今天有两个日程", "calendar", 20L, key = "calendar"),
                ContextBlock.of(ContextBlockKind.APP_DATA, "最近发了一条动态", "moments", 20L, key = "moments"),
            ),
        )
        assertEquals(4, result.usable.size)
        assertEquals(1, result.skipped.size)
        assertEquals(listOf(receipt), result.receipts)
        assertEquals(2, result.ofKind(ContextBlockKind.APP_DATA).size)
        assertNotNull(result.find(ContextBlockKind.APP_DATA, "calendar"))
        assertEquals("最近发了一条动态", result.find(ContextBlockKind.APP_DATA, "moments")?.text)
        assertNull(result.find(ContextBlockKind.WORD_COUNT))
        assertTrue(result.skipped.all { it.text.isEmpty() })
    }
}
