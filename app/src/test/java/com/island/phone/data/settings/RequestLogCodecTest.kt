package com.island.phone.data.settings

import com.island.phone.net.FormatTier
import com.island.phone.net.RequestRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestLogCodecTest {

    private fun entry(id: String, character: String = "阿远") =
        RequestLogEntry(requestId = id, scene = "chat", taskKey = "chat", characterName = character)

    @Test
    fun roundTripKeepsEveryField() {
        val list = listOf(
            RequestLogEntry("r1", "chat", "group", "阿远", "json", true, true, 2, true),
            entry("r2"),
        )
        assertEquals(list, RequestLogCodec.decode(RequestLogCodec.encode(list)))
    }

    @Test
    fun emptyAndNullReadAsEmpty() {
        assertTrue(RequestLogCodec.decode(null).isEmpty())
        assertTrue(RequestLogCodec.decode("").isEmpty())
        assertEquals("", RequestLogCodec.encode(emptyList()))
    }

    @Test
    fun separatorsInsideNamesDoNotBreakTheRecord() {
        val list = listOf(entry("r1", "阿\n远\u001F小"))
        val back = RequestLogCodec.decode(RequestLogCodec.encode(list))
        assertEquals(1, back.size)
        assertEquals("阿 远 小", back.single().characterName)
    }

    @Test
    fun brokenLinesAreSkipped() {
        val good = RequestLogCodec.encode(listOf(entry("r1")))
        val text = "乱码\n" + good + "\na\u001Fb"
        assertEquals(listOf("r1"), RequestLogCodec.decode(text).map { it.requestId })
    }

    @Test
    fun newestComesFirstAndOnlyTheLatestTwentyStay() {
        var list = emptyList<RequestLogEntry>()
        for (i in 1..25) list = RequestLogCodec.add(list, entry("r$i"))
        assertEquals(RequestLogCodec.CAP, list.size)
        assertEquals("r25", list.first().requestId)
        assertEquals("r6", list.last().requestId)
    }

    @Test
    fun addingTheSameRequestAgainReplacesIt() {
        val list = RequestLogCodec.add(RequestLogCodec.add(emptyList(), entry("r1", "甘")), entry("r1", "乙"))
        assertEquals(1, list.size)
        assertEquals("乙", list.single().characterName)
    }

    @Test
    fun attachFillsTheRecordOfOneRequestOnly() {
        val list = listOf(entry("r1"), entry("r2"))
        val out = RequestLogCodec.attach(list, "r2", RequestRecord(FormatTier.JSON_MODE, downgraded = true, rescued = false, retries = 2))
        assertFalse(out[0].hasRecord)
        val e = out[1]
        assertTrue(e.hasRecord)
        assertEquals("json", e.tier)
        assertTrue(e.downgraded)
        assertFalse(e.rescued)
        assertEquals(2, e.retries)
    }
}
