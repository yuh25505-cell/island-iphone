package com.island.phone.net

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatProbeTest {

    @Test
    fun cleanJsonObjectPasses() {
        assertTrue(FormatProbe.isProbeReply("""{"ok": true}"""))
        assertTrue(FormatProbe.isProbeReply("  {\"ok\":false}\n"))
    }

    @Test
    fun wrappedOrChattyRepliesFail() {
        assertFalse(FormatProbe.isProbeReply("""Sure! {"ok": true}"""))
        assertFalse(FormatProbe.isProbeReply("""```json
{"ok": true}
```"""))
        assertFalse(FormatProbe.isProbeReply("""{"done": true}"""))
        assertFalse(FormatProbe.isProbeReply(""))
    }

    @Test
    fun tierComesFromKeyAndDefaultsToAuto() {
        assertTrue(FormatTier.fromKey("json") == FormatTier.JSON_MODE)
        assertTrue(FormatTier.fromKey(null) == FormatTier.AUTO)
        assertTrue(FormatTier.fromKey("nonsense") == FormatTier.AUTO)
    }

    @Test
    fun onlyStructuredAndJsonModeAreActiveWhenAStructureIsGiven() {
        val base = ApiConfig(ApiFormat.OPENAI, "https://x", "k", "m")
        val plainRequest = ChatRequest(messages = emptyList())
        val shaped = ChatRequest(messages = emptyList(), structure = OutputStructures.CHAT_MESSAGES)
        assertTrue(base.copy(formatTier = FormatTier.STRUCTURED).activeTier(plainRequest) == FormatTier.PLAIN)
        assertTrue(base.copy(formatTier = FormatTier.STRUCTURED).activeTier(shaped) == FormatTier.STRUCTURED)
        assertTrue(base.copy(formatTier = FormatTier.JSON_MODE).activeTier(shaped) == FormatTier.JSON_MODE)
        assertTrue(base.copy(formatTier = FormatTier.AUTO).activeTier(shaped) == FormatTier.PLAIN)
        assertTrue(base.copy(formatTier = FormatTier.PLAIN).activeTier(shaped) == FormatTier.PLAIN)
    }
}
