package com.island.phone.ai.preset.official

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.island.phone.ai.context.ContextScenes
import com.island.phone.ai.prompt.BANNED_GENERAL_TEXT
import com.island.phone.ai.prompt.HARMONY_GENERAL_TEXT
import com.island.phone.ai.prompt.PromptVariables
import com.island.phone.ai.prompt.SYSTEM_CORE_GENERAL_TEXT
import com.island.phone.ai.prompt.WORLD_SETTING_GENERAL_TEXT
import com.island.phone.ai.prompt.WordLimit
import com.island.phone.data.db.DB_NAME
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.preset.PresetBootstrap
import com.island.phone.data.preset.PresetItemDraft
import com.island.phone.data.preset.PresetRepository
import com.island.phone.data.preset.builtinOfficialSeed
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 栖迟官方预设：编号是定稿编号、顺序是定稿顺序、任务条目各自限定在自己的任务、正文和定稿对得上、
// 番外小剧场（含原来的 if 线）带「默认不计入主线记忆」标记、恢复默认能补回被删的官方条目；
// 只带梦境、小剧场用得上的通用条目，只有梦境用的（生活与底线、记忆）限定在梦境任务里
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DreamPresetOfficialTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var db: IslandDatabase? = null

    private val seed = DreamPresetOfficial.seed()!!
    private val items get() = seed.items.map { it.item }

    private fun item(code: String) = items.first { it.stableCode == code }

    private fun body(code: String): String = item(code).body

    // 栖迟预设里的通用条目和读取条目：没有聊天专用的几条，也没有角色状态、时间、驱动、联动、计划
    private val generalCodes = listOf("A1", "A2", "A3", "A7", "A8", "A9", "A10", "A11", "A12")
    private val readCodes = listOf("B1", "B2", "B8")

    @After
    fun cleanup() {
        db?.close()
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun codesAreFinalCodesInFinalOrder() {
        val expected = generalCodes + readCodes + (28..33).map { "C$it" } + "C35"
        assertEquals(expected, items.map { it.stableCode })
        assertEquals(items.size, items.map { it.stableCode }.toSet().size)
        assertEquals(items.map { it.sortOrder }.sorted(), items.map { it.sortOrder })
        assertEquals(PresetScene.DREAM, seed.profile.scene)
        assertEquals(DreamPresetOfficial.NAME, seed.profile.name)
        assertTrue(seed.profile.official)
    }

    @Test
    fun chatAndMeetOnlyItemsAreNotInTheDreamPreset() {
        listOf("A4", "A5", "A6", "A13", "B3", "B4", "B5", "B6", "B7").forEach { code ->
            assertFalse(code, items.any { it.stableCode == code })
        }
    }

    @Test
    fun generalItemsKeepTheChatPresetCodesAndNames() {
        val chat = ChatPresetOfficial.seed()!!.items.map { it.item }
        listOf("A1", "A2", "A3", "A9", "A11", "A12", "B1", "B8").forEach { code ->
            assertEquals(
                chat.first { it.stableCode == code }.displayName,
                item(code).displayName,
            )
        }
    }

    @Test
    fun generalItemsUseTheGeneralVersions() {
        assertEquals(WORLD_SETTING_GENERAL_TEXT, body("A2"))
        assertEquals(SYSTEM_CORE_GENERAL_TEXT, body("A3"))
        assertEquals(BANNED_GENERAL_TEXT, body("A7"))
        assertEquals(HARMONY_GENERAL_TEXT, body("A8"))
    }

    @Test
    fun everyTaskItemIsLimitedToItsOwnDreamTask() {
        (28..33).forEach { assertEquals("C$it", "[\"dream\"]", item("C$it").taskLimit) }
        assertEquals("[\"dream_theater\"]", item("C35").taskLimit)
        assertFalse(items.any { it.stableCode == "C34" })
        assertFalse(items.any { it.stableCode == "C36" })
    }

    @Test
    fun onlyDreamUsesLifeAndBottomLineAndMemory() {
        assertEquals("[\"dream\"]", item("A3").taskLimit)
        assertEquals("[\"dream\"]", item("B1").taskLimit)
        listOf("A1", "A2", "A7", "A8", "A9", "A10", "A11", "A12", "B2", "B8").forEach {
            assertEquals(it, "[]", item(it).taskLimit)
        }
    }

    @Test
    fun everythingIsOnByDefault() {
        items.forEach { assertTrue(it.stableCode, it.enabled) }
    }

    @Test
    fun formatItemEndsTheDreamGroupAndNamesMatchTheFinalDraft() {
        assertEquals("C35", items.last().stableCode)
        assertTrue(body("C33").startsWith("输出格式（必须遵守）"))
        assertEquals("栖迟·文游规则", item("C28").displayName)
        assertEquals("栖迟·开场", item("C29").displayName)
        assertEquals("栖迟·选项写法", item("C30").displayName)
        assertEquals("栖迟·分支与结局", item("C31").displayName)
        assertEquals("栖迟·节奏与篇幅", item("C32").displayName)
        assertEquals("栖迟·输出格式", item("C33").displayName)
        assertEquals("栖迟·番外小剧场", item("C35").displayName)
        assertFalse(items.any { it.displayName.contains("if") })
    }

    @Test
    fun builtinSeedOfTheSceneIsThisPreset() {
        assertEquals(seed.items.map { it.item.stableCode }, builtinOfficialSeed(PresetScene.DREAM)!!.items.map { it.item.stableCode })
    }

    @Test
    fun textsMatchTheFinalDraftAndHaveNoOldWording() {
        assertTrue(body("C30").contains("「推开那扇一直在响的门」「跟着穿红雨衣的小孩走」「假装没看见，继续找钥匙」"))
        assertTrue(body("C33").contains("「类型」只能是：好梦、噩梦、怅然、怪梦、隐藏，五选一。"))
        assertTrue(body("C35").contains("【小剧场】小剧场的名字"))
        assertTrue(body("C35").contains("如果当年没有分开"))
        assertFalse(body("C35").contains("【番外】"))
        assertFalse(body("C35").contains("【未完】"))
        val banned = listOf(Regex("""\[\]"""), Regex("silent"), Regex("上面几段"), Regex("下面几段"), Regex("见最后"), Regex("最前面"), Regex("最后面"))
        items.filter { it.stableCode.startsWith("C") }.forEach { item ->
            banned.forEach { rule ->
                assertFalse("${item.stableCode} 里还有旧说法：${rule.pattern}", rule.containsMatchIn(item.body))
            }
        }
    }

    @Test
    fun wordCountVariablesFollowTheSentenceAndTheSentenceDisappearsWhenEmpty() {
        val limits = mapOf(
            "dream_round" to WordLimit(300, 500),
            "dream_wake" to WordLimit(100, 200),
            "theater" to WordLimit(null, 400),
        )
        val pace = PromptVariables.expand(body("C32"), limits)
        assertTrue(pace.contains("结局那一轮可以长一些。每一轮正文的字数在300到500字之间。醒来那一段的字数在100到200字之间。"))
        val theater = PromptVariables.expand(body("C35"), limits)
        assertTrue(theater.contains("不拖成长篇。字数不超过400字。"))

        listOf("C32" to "结局那一轮可以长一些。", "C35" to "不拖成长篇。").forEach { (code, tail) ->
            val empty = PromptVariables.expand(body(code), emptyMap())
            assertTrue(code, empty.contains(tail))
            assertFalse(code, empty.contains("字数}}"))
            assertFalse(code, empty.contains("字数在"))
            assertFalse(code, empty.contains(tail + "每"))
        }
    }

    @Test
    fun onlyTheTheaterTaskNeverWritesMemory() {
        assertTrue(DreamPresetOfficial.neverWritesMemory(item("C35")))
        (items - item("C35")).forEach { assertFalse(it.stableCode, DreamPresetOfficial.neverWritesMemory(it)) }
        assertTrue(ContextScenes.neverWritesMemory("dream_theater"))
        assertFalse(ContextScenes.neverWritesMemory("dream"))
    }

    @Test
    fun restoringDefaultsBringsBackADeletedOfficialItemAndKeepsCustomItems() {
        runBlocking {
            val d = IslandDatabase.build(context)
            db = d
            d.openHelper.writableDatabase
            PresetBootstrap(d, clock = { 1L }).run()
            val repo = PresetRepository(d, clock = { 2000L })
            val dream = d.presetDao().inUseOfScene(PresetScene.DREAM)!!
            val rules = d.presetDao().itemsOf(dream.id).first { it.stableCode == "C28" }
            d.presetDao().deleteItem(rules.id)
            assertFalse(d.presetDao().itemsOf(dream.id).any { it.stableCode == "C28" })

            val customId = repo.addItem(dream.id, PresetItemDraft("我的条目", "标题", "正文", listOf("dream")))!!
            assertTrue(repo.restoreProfileDefaults(dream.id))
            val after = d.presetDao().itemsOf(dream.id)
            val official = seed.items.map { it.item.stableCode }
            assertEquals(official, after.dropLast(1).map { it.stableCode })
            assertEquals(customId, after.last().id)
            assertEquals(official.size + 1, after.size)
        }
    }

    @Test
    fun startupCleanupRemovesTheOldIfLineItemAndLeavesTheRest() {
        runBlocking {
            val d = IslandDatabase.build(context)
            db = d
            d.openHelper.writableDatabase
            val boot = PresetBootstrap(d, clock = { 1L })
            boot.run()
            val dream = d.presetDao().inUseOfScene(PresetScene.DREAM)!!
            val before = d.presetDao().itemsOf(dream.id)
            val theater = before.first { it.stableCode == "C35" }
            d.presetDao().insertItem(
                theater.copy(id = 0, stableCode = "C34", displayName = "栖迟·if线番外", taskLimit = "[\"dream_if\"]"),
            )
            assertTrue(d.presetDao().itemsOf(dream.id).any { it.stableCode == "C34" })

            assertEquals(0, boot.run())
            val after = d.presetDao().itemsOf(dream.id)
            assertFalse(after.any { it.stableCode == "C34" })
            assertEquals(before.map { it.stableCode }, after.map { it.stableCode })
        }
    }
}
