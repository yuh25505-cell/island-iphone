package com.island.phone.ai.memory.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryListCodecTest {

    @Test
    fun roundTripKeepsQuotesBackslashesAndNewlines() {
        val items = listOf("小明", "他说\"你好\"", "a\\b", "第一行\n第二行", "unknown:路人甲")
        assertEquals(items, MemoryListCodec.decode(MemoryListCodec.encode(items)))
    }

    @Test
    fun emptyAndBrokenTextsGiveAnEmptyList() {
        assertTrue(MemoryListCodec.decode(null).isEmpty())
        assertTrue(MemoryListCodec.decode("").isEmpty())
        assertTrue(MemoryListCodec.decode("[]").isEmpty())
        assertTrue(MemoryListCodec.decode("abc").isEmpty())
    }

    @Test
    fun spacesBetweenItemsAreFine() {
        assertEquals(listOf("a", "b"), MemoryListCodec.decode(" [ \"a\" , \"b\" ] "))
    }

    @Test
    fun unicodeEscapesAreRead() {
        assertEquals(listOf("小"), MemoryListCodec.decode("[\"\\u5c0f\"]"))
    }
}
