package com.island.phone.ai.preset.official

import com.island.phone.ai.prompt.BANNED_GENERAL_TEXT
import com.island.phone.ai.prompt.HARMONY_GENERAL_TEXT
import com.island.phone.ai.prompt.MEET_TIME_TEXT
import com.island.phone.ai.prompt.PromptSlot
import com.island.phone.ai.prompt.SUMMARY_CHARACTER_TEXT
import com.island.phone.ai.prompt.SUMMARY_USER_TEXT
import com.island.phone.ai.prompt.SYSTEM_CORE_GENERAL_TEXT
import com.island.phone.ai.prompt.WORLD_SETTING_GENERAL_TEXT
import com.island.phone.data.db.preset.PresetScene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 通用条目分场景表：每个条目去哪些场景，和你定下来的那张表一格一格对上
class OfficialSceneTableTest {

    private val chat = SceneCol.CHAT
    private val meet = SceneCol.MEET
    private val dream = SceneCol.DREAM
    private val theater = SceneCol.THEATER
    private val summary = SceneCol.SUMMARY

    private val expected: Map<PromptSlot, Set<SceneCol>> = mapOf(
        PromptSlot.WORLD_TOP to setOf(chat, meet, dream, theater, summary),
        PromptSlot.WORLD_SETTING to setOf(chat, meet, dream, theater),
        PromptSlot.SYSTEM_CORE to setOf(chat, meet, dream),
        PromptSlot.REALNESS to setOf(chat),
        PromptSlot.CHAT_HABIT to setOf(chat),
        PromptSlot.STYLE to setOf(chat),
        PromptSlot.BANNED to setOf(chat, meet, dream, theater),
        PromptSlot.HARMONY to setOf(chat, meet, dream, theater),
        PromptSlot.MODEL_TUNE to setOf(chat, meet, dream, theater),
        PromptSlot.WORLD_BEFORE to setOf(chat, meet, dream, theater),
        PromptSlot.CHARACTER to setOf(chat, meet, dream, theater, summary),
        PromptSlot.USER to setOf(chat, meet, dream, theater, summary),
        PromptSlot.MEMORY to setOf(chat, meet, dream),
        PromptSlot.WORLD_MIDDLE to setOf(chat, meet, dream, theater),
        PromptSlot.STATE to setOf(chat),
        PromptSlot.TIME to setOf(chat, meet),
        PromptSlot.DRIVE to setOf(chat, meet),
        PromptSlot.LINKS to setOf(chat, meet),
        PromptSlot.PLANS to setOf(chat, meet),
        PromptSlot.WORLD_AFTER to setOf(chat, meet, dream, theater),
    )

    @Test
    fun everyGeneralItemGoesToExactlyTheScenesInTheTable() {
        val general = PromptSlot.values().filter { it.task == null }
        assertEquals(expected.keys, general.toSet())
        expected.forEach { (slot, scenes) -> assertEquals(slot.name, scenes, OfficialSceneTable.scenesOf(slot)) }
    }

    @Test
    fun taskItemsAreNotInTheTable() {
        PromptSlot.values().filter { it.task != null }.forEach {
            assertTrue(it.name, OfficialSceneTable.scenesOf(it).isEmpty())
        }
    }

    @Test
    fun eachPresetTakesOnlyItsOwnScenes() {
        assertEquals(setOf(chat), OfficialSceneTable.columnsOf(PresetScene.CHAT))
        assertEquals(setOf(meet), OfficialSceneTable.columnsOf(PresetScene.MEET))
        assertEquals(setOf(dream, theater), OfficialSceneTable.columnsOf(PresetScene.DREAM))
        assertEquals(setOf(summary), OfficialSceneTable.columnsOf(PresetScene.MEMORY_SUMMARY))
        assertTrue(OfficialSceneTable.columnsOf("别的").isEmpty())
        assertTrue(OfficialSceneTable.appliesTo(PromptSlot.STATE, PresetScene.CHAT))
        assertFalse(OfficialSceneTable.appliesTo(PromptSlot.STATE, PresetScene.MEET))
        assertFalse(OfficialSceneTable.appliesTo(PromptSlot.MEMORY, PresetScene.MEMORY_SUMMARY))
        assertTrue(OfficialSceneTable.appliesTo(PromptSlot.USER, PresetScene.MEMORY_SUMMARY))
    }

    @Test
    fun dreamPresetLimitsItemsThatOnlyOneOfDreamAndTheaterUses() {
        assertEquals(listOf("dream"), OfficialSceneTable.taskLimitOf(PromptSlot.SYSTEM_CORE, PresetScene.DREAM))
        assertEquals(listOf("dream"), OfficialSceneTable.taskLimitOf(PromptSlot.MEMORY, PresetScene.DREAM))
        assertTrue(OfficialSceneTable.taskLimitOf(PromptSlot.WORLD_SETTING, PresetScene.DREAM).isEmpty())
        assertTrue(OfficialSceneTable.taskLimitOf(PromptSlot.BANNED, PresetScene.DREAM).isEmpty())
        assertTrue(OfficialSceneTable.taskLimitOf(PromptSlot.SYSTEM_CORE, PresetScene.CHAT).isEmpty())
        assertTrue(OfficialSceneTable.taskLimitOf(PromptSlot.SYSTEM_CORE, PresetScene.MEET).isEmpty())
    }

    @Test
    fun phoneChannelIsItsOwnChatOnlyItem() {
        assertEquals("A13", OfficialSceneTable.PHONE_CHANNEL_CODE)
        assertEquals("手机与渠道", OfficialSceneTable.PHONE_CHANNEL_NAME)
        val chatSeed = ChatPresetOfficial.seed()!!.items.map { it.item.stableCode }
        assertTrue("A13" in chatSeed)
        listOf(MeetPresetOfficial.seed(), DreamPresetOfficial.seed(), MemorySummaryPresetOfficial.seed()).forEach { seed ->
            assertFalse(seed!!.items.any { it.item.stableCode == "A13" })
        }
    }

    @Test
    fun specialVersionsGoToTheRightPresetsOnly() {
        // 世界设定：聊天、相遇、栖迟都只用通用部分
        listOf(PresetScene.CHAT, PresetScene.MEET, PresetScene.DREAM).forEach {
            assertEquals(WORLD_SETTING_GENERAL_TEXT, OfficialSceneTable.variantOf(PromptSlot.WORLD_SETTING, it)!!.body)
        }
        // 生活与底线、禁用表达、世界书协同说明：相遇、栖迟用通用版，聊天用原来的
        listOf(PresetScene.MEET, PresetScene.DREAM).forEach {
            assertEquals(SYSTEM_CORE_GENERAL_TEXT, OfficialSceneTable.variantOf(PromptSlot.SYSTEM_CORE, it)!!.body)
            assertEquals(BANNED_GENERAL_TEXT, OfficialSceneTable.variantOf(PromptSlot.BANNED, it)!!.body)
            assertEquals(HARMONY_GENERAL_TEXT, OfficialSceneTable.variantOf(PromptSlot.HARMONY, it)!!.body)
        }
        listOf(PromptSlot.SYSTEM_CORE, PromptSlot.BANNED, PromptSlot.HARMONY).forEach {
            assertNull(it.name, OfficialSceneTable.variantOf(it, PresetScene.CHAT))
        }
        // 时间：只有相遇有自己的版本
        val time = OfficialSceneTable.variantOf(PromptSlot.TIME, PresetScene.MEET)!!
        assertEquals("时间", time.label)
        assertEquals("现在", time.title)
        assertEquals(MEET_TIME_TEXT, time.body)
        assertNull(OfficialSceneTable.variantOf(PromptSlot.TIME, PresetScene.CHAT))
        // 总结：角色资料、用户资料用总结专用说法
        assertEquals(SUMMARY_CHARACTER_TEXT, OfficialSceneTable.variantOf(PromptSlot.CHARACTER, PresetScene.MEMORY_SUMMARY)!!.body)
        assertEquals(SUMMARY_USER_TEXT, OfficialSceneTable.variantOf(PromptSlot.USER, PresetScene.MEMORY_SUMMARY)!!.body)
        assertNull(OfficialSceneTable.variantOf(PromptSlot.CHARACTER, PresetScene.CHAT))
        assertNotNull(OfficialSceneTable.variantOf(PromptSlot.WORLD_SETTING, PresetScene.MEET))
    }
}
