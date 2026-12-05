package com.island.phone.ai.prompt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotCodecTest {

    @Test
    fun roundTripKeepsEveryFieldIncludingTrickyText() {
        val tricky = "他说：\"你好\"\n第二行\t制表\\反斜杠\u0001控制符 😀 {\"a\":[1,2]}"
        val list = listOf(
            PromptSegment(7L, "A1", "通用条目", tricky, false),
            PromptSegment(0L, PromptSegment.TAIL_CODE, "本轮原文", "最新一句", false),
            PromptSegment(9L, "FORMAT", "格式", "输出要求", true),
        )
        assertEquals(list, SnapshotCodec.decode(SnapshotCodec.encode(list)))
    }

    @Test
    fun emptyListRoundTrips() {
        assertEquals("[]", SnapshotCodec.encode(emptyList()))
        assertTrue(SnapshotCodec.decode("[]").isEmpty())
    }

    @Test
    fun garbageReadsAsEmptyWithoutCrashing() {
        assertTrue(SnapshotCodec.decode("").isEmpty())
        assertTrue(SnapshotCodec.decode("不是 JSON").isEmpty())
        assertTrue(SnapshotCodec.decode("[{\"id\":1,").isEmpty())
    }

    @Test
    fun unknownFieldsAreSkipped() {
        val json = "[{\"id\":3,\"extra\":\"x\",\"code\":\"A\",\"name\":\"n\",\"task\":true,\"more\":12,\"text\":\"t\"}]"
        assertEquals(listOf(PromptSegment(3L, "A", "n", "t", true)), SnapshotCodec.decode(json))
    }

    @Test
    fun unicodeEscapesAreUnderstood() {
        val json = "[{\"id\":1,\"code\":\"A\",\"name\":\"n\",\"task\":false,\"text\":\"\\u4f60\\u597d\"}]"
        assertEquals("你好", SnapshotCodec.decode(json).single().text)
    }
}
