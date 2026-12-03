package com.island.phone.data.settings

import com.island.phone.net.FormatTier
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiTierRulesTest {

    private val base = ApiKindConfig(baseUrl = "https://x.com", apiKey = "k", model = "m")

    @Test
    fun autoUsesProbedTierAndFallsBackToPlain() {
        assertEquals(FormatTier.PLAIN, base.resolvedTier())
        assertEquals(FormatTier.JSON_MODE, base.copy(probedTier = FormatTier.JSON_MODE).resolvedTier())
        assertEquals(FormatTier.STRUCTURED, base.copy(probedTier = FormatTier.STRUCTURED).resolvedTier())
    }

    @Test
    fun manualChoiceBeatsProbedTier() {
        val c = base.copy(formatTier = FormatTier.PLAIN, probedTier = FormatTier.STRUCTURED)
        assertEquals(FormatTier.PLAIN, c.resolvedTier())
        val d = base.copy(formatTier = FormatTier.STRUCTURED)
        assertEquals(FormatTier.STRUCTURED, d.resolvedTier())
    }

    @Test
    fun changingModelKeyUrlOrFormatClearsProbedTier() {
        val probed = base.copy(probedTier = FormatTier.STRUCTURED)
        assertNull(probed.copy(model = "other").forSaving(probed).probedTier)
        assertNull(probed.copy(apiKey = "k2").forSaving(probed).probedTier)
        assertNull(probed.copy(baseUrl = "https://y.com").forSaving(probed).probedTier)
        assertNull(probed.copy(format = com.island.phone.net.ApiFormat.CLAUDE).forSaving(probed).probedTier)
    }

    @Test
    fun otherChangesKeepProbedTier() {
        val probed = base.copy(probedTier = FormatTier.JSON_MODE)
        assertEquals(FormatTier.JSON_MODE, probed.copy(stream = false).forSaving(probed).probedTier)
        assertEquals(FormatTier.JSON_MODE, probed.copy(model = " m ").forSaving(probed).probedTier)
        assertEquals(
            FormatTier.JSON_MODE,
            probed.copy(formatTier = FormatTier.PLAIN).forSaving(probed).probedTier,
        )
        assertEquals(FormatTier.JSON_MODE, probed.forSaving(null).probedTier)
    }

    @Test
    fun sameConnectionIgnoresSpaces() {
        assertTrue(base.sameConnection(base.copy(baseUrl = " https://x.com ")))
        assertFalse(base.sameConnection(base.copy(model = "n")))
    }

    @Test
    fun valueTextShowsChoiceOrProbedLevel() {
        assertEquals("自动", base.tierValueText())
        assertEquals("自动（第 2 档）", base.copy(probedTier = FormatTier.JSON_MODE).tierValueText())
        assertEquals("纯文字", base.copy(formatTier = FormatTier.PLAIN).tierValueText())
        assertEquals("结构化输出", base.copy(formatTier = FormatTier.STRUCTURED).tierValueText())
    }

    @Test
    fun tiersSurviveExportAndImport() {
        val c = base.copy(formatTier = FormatTier.JSON_MODE, probedTier = FormatTier.STRUCTURED)
        val back = kindConfigFromJson(JSONObject(c.toJson().toString()), ApiKind.CHAT)
        assertEquals(FormatTier.JSON_MODE, back.formatTier)
        assertEquals(FormatTier.STRUCTURED, back.probedTier)
    }

    @Test
    fun oldFilesWithoutTierFieldsLoadAsAuto() {
        val old = JSONObject().put("format", "OPENAI").put("baseUrl", "u").put("apiKey", "k").put("model", "m")
        val c = kindConfigFromJson(old, ApiKind.CHAT)
        assertEquals(FormatTier.AUTO, c.formatTier)
        assertNull(c.probedTier)
    }
}
