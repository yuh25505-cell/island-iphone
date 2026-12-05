package com.island.phone.ai.preset.official

import com.island.phone.data.db.preset.PresetScene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 聊天官方预设：编号是定稿编号、顺序是定稿顺序、任务条目各归各的任务、正文里没有旧说法
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatPresetOfficialTest {

    private val seed = ChatPresetOfficial.seed()!!
    private val items get() = seed.items.map { it.item }

    private fun body(code: String): String = items.first { it.stableCode == code }.body

    @Test
    fun codesAreFinalCodesInFinalOrder() {
        val expected = (1..12).map { "A$it" } + (1..8).map { "B$it" } + (1..14).map { "C$it" }
        assertEquals(expected, items.map { it.stableCode })
        assertEquals(items.size, items.map { it.stableCode }.toSet().size)
        assertEquals(items.map { it.sortOrder }.sorted(), items.map { it.sortOrder })
        assertEquals(PresetScene.CHAT, seed.profile.scene)
        assertTrue(seed.profile.official)
    }

    @Test
    fun generalItemsFollowTheFinalNumbering() {
        assertEquals("世界书·最高", items.first { it.stableCode == "A1" }.displayName)
        assertEquals("岛屿机世界设定", items.first { it.stableCode == "A2" }.displayName)
        assertEquals("角色的生活与底线", items.first { it.stableCode == "A3" }.displayName)
        assertEquals("语言与文风规则", items.first { it.stableCode == "A6" }.displayName)
        assertEquals("模型微调", items.first { it.stableCode == "A9" }.displayName)
        assertEquals("当前角色资料", items.first { it.stableCode == "A11" }.displayName)
        assertEquals("用户资料", items.first { it.stableCode == "A12" }.displayName)
        assertEquals("记忆", items.first { it.stableCode == "B1" }.displayName)
        assertEquals("世界书·后", items.first { it.stableCode == "B8" }.displayName)
    }

    @Test
    fun taskItemsAreLimitedToTheirOwnTask() {
        (1..7).forEach { assertEquals("[\"chat\"]", items.first { item -> item.stableCode == "C$it" }.taskLimit) }
        (8..13).forEach { assertEquals("[\"group\"]", items.first { item -> item.stableCode == "C$it" }.taskLimit) }
        assertEquals("[\"chat_active\"]", items.first { it.stableCode == "C14" }.taskLimit)
        (1..12).forEach { assertEquals("[]", items.first { item -> item.stableCode == "A$it" }.taskLimit) }
        (1..8).forEach { assertEquals("[]", items.first { item -> item.stableCode == "B$it" }.taskLimit) }
    }

    @Test
    fun legacyCodesPointBackToOldItemNames() {
        assertEquals("STYLE", ChatPresetOfficial.legacyCodes["A6"])
        assertEquals("WORLD_SETTING", ChatPresetOfficial.legacyCodes["A2"])
        assertEquals("CHARACTER", ChatPresetOfficial.legacyCodes["A11"])
        assertEquals("MEMORY", ChatPresetOfficial.legacyCodes["B1"])
        assertEquals("CHAT_FORMAT", ChatPresetOfficial.legacyCodes["C7"])
    }

    @Test
    fun silentReadOnlyInPrivateAndGroupNotInActive() {
        listOf("C4", "C7", "C9", "C10", "C12", "C13").forEach { assertTrue(it, body(it).contains("silent")) }
        val active = body("C14")
        assertFalse(active.contains("silent"))
        assertTrue(active.contains("至少发出一条消息"))
    }

    @Test
    fun noOldEmptyArrayOrPositionDependentWording() {
        val banned = listOf(Regex("""\[\]"""), Regex("上面几段"), Regex("下面几段"), Regex("见最后"), Regex("最前面"), Regex("最后面"))
        items.filter { it.stableCode.startsWith("C") }.forEach { item ->
            banned.forEach { rule ->
                assertFalse("${item.stableCode} 里还有旧说法：${rule.pattern}", rule.containsMatchIn(item.body))
            }
        }
    }

    @Test
    fun formatItemsAreLastInTheirTaskAndEveryItemHasATitleRuleOfItsOwn() {
        assertNotNull(items.firstOrNull { it.stableCode == "C7" })
        val chatTask = items.filter { it.taskLimit == "[\"chat\"]" }
        assertEquals("C7", chatTask.last().stableCode)
        val groupTask = items.filter { it.taskLimit == "[\"group\"]" }
        assertEquals("C13", groupTask.last().stableCode)
        items.filter { it.stableCode.startsWith("A") && it.stableCode !in setOf("A1", "A10") }.forEach {
            assertTrue(it.stableCode, it.promptTitle.isNotBlank())
        }
    }
}
