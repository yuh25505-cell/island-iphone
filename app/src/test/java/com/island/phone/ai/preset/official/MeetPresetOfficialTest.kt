package com.island.phone.ai.preset.official

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.island.phone.ai.prompt.PromptDefaults
import com.island.phone.ai.prompt.PromptVariables
import com.island.phone.ai.prompt.WordLimit
import com.island.phone.data.db.DB_NAME
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.preset.OldPresetConverter
import com.island.phone.data.preset.PresetRepository
import com.island.phone.data.preset.builtinOfficialSeed
import com.island.phone.data.preset.legacyCodesOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 相遇官方预设：编号是定稿编号、顺序是定稿顺序、任务条目都限定在相遇任务、正文和定稿对得上、恢复默认认得旧编号
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MeetPresetOfficialTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var db: IslandDatabase? = null

    private val seed = MeetPresetOfficial.seed()!!
    private val items get() = seed.items.map { it.item }

    private fun body(code: String): String = items.first { it.stableCode == code }.body

    @After
    fun cleanup() {
        db?.close()
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun codesAreFinalCodesInFinalOrder() {
        val expected = (1..12).map { "A$it" } + (1..8).map { "B$it" } + (15..26).map { "C$it" }
        assertEquals(expected, items.map { it.stableCode })
        assertEquals(items.size, items.map { it.stableCode }.toSet().size)
        assertEquals(items.map { it.sortOrder }.sorted(), items.map { it.sortOrder })
        assertEquals(PresetScene.MEET, seed.profile.scene)
        assertEquals(MeetPresetOfficial.NAME, seed.profile.name)
        assertTrue(seed.profile.official)
    }

    @Test
    fun generalItemsUseTheSameCodesAsTheChatPreset() {
        val chat = ChatPresetOfficial.seed()!!.items.map { it.item }
        listOf("A1", "A2", "A6", "A9", "A11", "A12", "B1", "B8").forEach { code ->
            assertEquals(
                chat.first { it.stableCode == code }.displayName,
                items.first { it.stableCode == code }.displayName,
            )
        }
    }

    @Test
    fun taskItemsAreAllLimitedToTheEncounterTask() {
        (15..26).forEach { assertEquals("[\"encounter\"]", items.first { item -> item.stableCode == "C$it" }.taskLimit) }
        (1..12).forEach { assertEquals("[]", items.first { item -> item.stableCode == "A$it" }.taskLimit) }
        (1..8).forEach { assertEquals("[]", items.first { item -> item.stableCode == "B$it" }.taskLimit) }
        assertFalse(items.any { it.stableCode == "C27" })
    }

    @Test
    fun onlyTheFollowSceneStyleIsOnByDefault() {
        assertFalse(items.first { it.stableCode == "C16" }.enabled)
        assertFalse(items.first { it.stableCode == "C17" }.enabled)
        assertFalse(items.first { it.stableCode == "C18" }.enabled)
        assertTrue(items.first { it.stableCode == "C19" }.enabled)
        items.filter { it.stableCode !in setOf("C16", "C17", "C18", "B5") }.forEach {
            assertTrue(it.stableCode, it.enabled)
        }
    }

    @Test
    fun formatItemIsLastAndNamedLikeTheFinalDraft() {
        assertEquals("C26", items.last().stableCode)
        assertTrue(body("C26").startsWith("输出格式（必须遵守）"))
        assertEquals("相遇·场景说明", items.first { it.stableCode == "C15" }.displayName)
        assertEquals("相遇·篇幅与节奏", items.first { it.stableCode == "C20" }.displayName)
        assertEquals("相遇·输出格式", items.first { it.stableCode == "C26" }.displayName)
    }

    @Test
    fun legacyCodesPointBackToOldItemNames() {
        assertEquals("ENC_SCENE", MeetPresetOfficial.legacyCodes["C15"])
        assertEquals("ENC_STYLE_D", MeetPresetOfficial.legacyCodes["C19"])
        assertEquals("ENC_FORMAT", MeetPresetOfficial.legacyCodes["C26"])
        assertEquals("STYLE", MeetPresetOfficial.legacyCodes["A6"])
        assertEquals(MeetPresetOfficial.legacyCodes, legacyCodesOf(PresetScene.MEET))
        assertEquals(seed.items.map { it.item.stableCode }, builtinOfficialSeed(PresetScene.MEET)!!.items.map { it.item.stableCode })
    }

    @Test
    fun textsMatchTheFinalDraftAndHaveNoOldWording() {
        assertTrue(body("C17").contains("呼吸、手指、肩膀、喉咙"))
        assertFalse(body("C17").contains("喉哙"))
        assertTrue(body("C25").contains("笼罩在朦胧的雨幕之中"))
        assertFalse(body("C25").contains("朝胧"))
        assertTrue(body("C20").contains("在有意思的地方多停一会，在没意思的地方一笔带过"))
        val banned = listOf(Regex("""\[\]"""), Regex("silent"), Regex("上面几段"), Regex("下面几段"), Regex("见最后"), Regex("最前面"), Regex("最后面"))
        items.filter { it.stableCode.startsWith("C") }.forEach { item ->
            banned.forEach { rule ->
                assertFalse("${item.stableCode} 里还有旧说法：${rule.pattern}", rule.containsMatchIn(item.body))
            }
        }
    }

    @Test
    fun wordCountVariableSitsInTheLengthAndFormatItemsAndDisappearsWhenEmpty() {
        val limits = mapOf("encounter" to WordLimit(300, 500))
        listOf("C20", "C26").forEach { code ->
            assertEquals(code, 1, Regex("""\{\{相遇字数\}\}""").findAll(body(code)).count())
            assertTrue(code, PromptVariables.expand(body(code), limits).contains("字数在300到500字之间。"))
            val empty = PromptVariables.expand(body(code), emptyMap())
            assertFalse(code, empty.contains("字数在"))
            assertFalse(code, empty.contains("{{相遇字数}}"))
        }
        val length = PromptVariables.expand(body("C20"), emptyMap())
        assertTrue(length.contains("不写一整场。{{user}}这一句很短、场面很静的时候，可以更短。"))
        val format = PromptVariables.expand(body("C26"), emptyMap())
        assertTrue(format.contains("二、篇幅\n\n具体写多长，按这一场发生了多少事来定"))
    }

    @Test
    fun restoringDefaultsOnAMigratedMeetPresetSwitchesToFinalCodesAndKeepsCustomItems() {
        runBlocking {
            val d = IslandDatabase.build(context)
            db = d
            d.openHelper.writableDatabase
            d.presetMigrationDao().writeAll(
                OldPresetConverter.convert(listOf(PromptDefaults.preset()), null, null, 1L),
                1L,
            )
            val repo = PresetRepository(d, clock = { 2000L })
            val meet = d.presetDao().inUseOfScene(PresetScene.MEET)!!
            val before = d.presetDao().itemsOf(meet.id).map { it.stableCode }
            assertTrue(before.contains("ENC_SCENE"))
            assertFalse(before.contains("C15"))

            val customId = repo.addItem(meet.id, com.island.phone.data.preset.PresetItemDraft("我的条目", "标题", "正文", listOf("encounter")))!!
            assertTrue(repo.restoreProfileDefaults(meet.id))
            val after = d.presetDao().itemsOf(meet.id)
            val official = seed.items.map { it.item.stableCode }
            assertEquals(official, after.dropLast(1).map { it.stableCode })
            assertEquals(customId, after.last().id)
            assertEquals(official.size + 1, after.size)
        }
    }
}
