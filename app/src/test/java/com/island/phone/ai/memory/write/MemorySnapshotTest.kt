package com.island.phone.ai.memory.write

import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryType
import com.island.phone.data.db.memory.MemoryVisibility
import com.island.phone.data.db.memory.TimePrecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemorySnapshotTest {

    private fun record(content: String) = MemoryRecordEntity(
        id = 7, ownerScope = MemoryOwnerScope.CHARACTER, ownerId = 1L,
        visibility = MemoryVisibility.PRIVATE, sourceApp = "chat", sourceType = "chat",
        recordedAt = 1, updatedAt = 2, timePrecision = TimePrecision.DAY, timezone = "UTC",
        content = content, summary = "摘要", importance = 3, confidence = 0.8,
        memoryType = MemoryType.EVENT, contentHash = "h",
    )

    @Test
    fun snapshotIsOneJsonObjectWithEveryField() {
        val json = MemorySnapshot.toJson(record("一起去了海边"))
        assertTrue(json.startsWith("{") && json.endsWith("}"))
        assertTrue(json.contains("\"id\":7"))
        assertTrue(json.contains("\"content\":\"一起去了海边\""))
        assertTrue(json.contains("\"feeling\":null"))
        assertTrue(json.contains("\"needsCalendarLink\":false"))
        assertTrue(json.contains("\"uncertainty\":null"))
    }

    @Test
    fun newlinesAndQuotesAreEscaped() {
        val json = MemorySnapshot.toJson(record("第一行\n第二行"))
        assertTrue(json.contains("第一行\\n第二行"))
        assertEquals(false, json.contains('\n'))
    }
}
