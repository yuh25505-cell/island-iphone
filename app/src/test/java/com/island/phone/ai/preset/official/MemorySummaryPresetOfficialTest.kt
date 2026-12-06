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
import com.island.phone.data.preset.PresetItemDraft
import com.island.phone.data.preset.PresetRepository
import com.island.phone.data.preset.builtinOfficialSeed
import com.island.phone.data.preset.legacyCodesOf
import com.island.phone.data.preset.presetTaskLimitsOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 记忆总结工具官方预设：编号是定稿编号、三组各自限定在自己的总结任务、只有「世界书·最高」一个位置条目、
// 输出都是 items 外壳、聊天总结带已读不回的说法、恢复默认和补条目都认得旧编号、一组总结可以复制给另一组
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MemorySummaryPresetOfficialTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var db: IslandDatabase? = null

    private val seed = MemorySummaryPresetOfficial.seed()!!
    private val items get() = seed.items.map { it.item }

    private fun item(code: String) = items.first { it.stableCode == code }

    private fun body(code: String): String = item(code).body

    @After
    fun cleanup() {
        db?.close()
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun codesAreFinalCodesInOrderAndOnlyTheHighestWorldbookSlotExists() {
        assertEquals(listOf("A1", "C37", "C27", "C36"), items.map { it.stableCode })
        assertEquals(items.map { it.sortOrder }.sorted(), items.map { it.sortOrder })
        assertEquals(items.size, items.map { it.sortOrder }.toSet().size)
        assertEquals(PresetScene.MEMORY_SUMMARY, seed.profile.scene)
        assertEquals(MemorySummaryPresetOfficial.NAME, seed.profile.name)
        assertTrue(seed.profile.official)
        assertEquals("世界书·最高", item("A1").displayName)
        assertFalse(items.any { it.stableCode in listOf("A4", "A10", "B2", "B8") })
        assertTrue(items.all { it.enabled })
        assertTrue(items.none { it.deletable })
    }

    @Test
    fun everyGroupIsLimitedToItsOwnSummaryTask() {
        assertEquals("[]", item("A1").taskLimit)
        assertEquals("[\"chat_summary\"]", item("C37").taskLimit)
        assertEquals("[\"encounter_summary\"]", item("C27").taskLimit)
        assertEquals("[\"dream_summary\"]", item("C36").taskLimit)
        assertEquals("聊天记忆总结", item("C37").displayName)
        assertEquals("相遇记忆总结", item("C27").displayName)
        assertEquals("栖迟·梦境记忆总结", item("C36").displayName)
        listOf("C37", "C27", "C36").forEach { code ->
            assertEquals(code, item(code).body, item(code).defaultBody)
        }
    }

    @Test
    fun allThreeUseTheItemsShellAndNoOldSixFieldFormatAndNeverMentionEmptyList() {
        listOf("C37", "C27", "C36").forEach { code ->
            val text = body(code)
            assertTrue(code, text.contains("输出格式（必须遵守）"))
            assertTrue(code, text.contains("{\"items\":[{\"memory_type\":\"event\""))
            assertFalse(code, text.contains("{\"items\":[]}"))
            assertFalse(code, text.contains("空列表"))
            assertFalse(code, text.contains("memories"))
            assertFalse(code, text.contains("\"weight\""))
            assertFalse(code, text.contains("\"promise\""))
            assertFalse(code, text.contains("上面几段"))
            assertFalse(code, text.contains("下面几段"))
        }
    }

    @Test
    fun chatSummaryTreatsSilentThoughtsAsTheCharactersOwnFeelingAndNotAMemoryOfItsOwn() {
        val text = body("C37")
        assertTrue(text.contains("已读不回的内心活动（类型是 silent，thought 是{{char}}当时的想法）"))
        assertTrue(text.contains("写进 feeling，或者并进相关的那件事里，不单独原样抄成一条记忆"))
        assertFalse(body("C27").contains("silent"))
        assertFalse(body("C36").contains("silent"))
    }

    @Test
    fun dreamSummaryAlwaysSaysItIsADreamAndNeverMakesPromises() {
        val text = body("C36")
        assertTrue(text.contains("content 里带上「梦见」或「梦里」"))
        assertTrue(text.contains("梦里不产生约定"))
        assertTrue(text.contains("一律写成 {\"start\":null,\"end\":null,\"precision\":\"unknown\",\"basis\":\"unknown\"}"))
    }

    @Test
    fun meetSummaryWordVariableFollowsTheSentenceAndDisappearsWhenEmpty() {
        val filled = PromptVariables.expand(body("C27"), mapOf("encounter_summary" to WordLimit(100, 300)))
        assertTrue(filled.contains("平淡的见面可以只有一条。总结字数在100到300字之间。"))
        val empty = PromptVariables.expand(body("C27"), emptyMap())
        assertTrue(empty.contains("平淡的见面可以只有一条。"))
        assertFalse(empty.contains("总结字数"))
        assertFalse(empty.contains("{{相遇总结字数}}"))
        assertFalse(body("C37").contains("字数}}"))
        assertFalse(body("C36").contains("字数}}"))
    }

    @Test
    fun legacyCodesPointBackToOldItemNames() {
        assertEquals("WORLD_TOP", MemorySummaryPresetOfficial.legacyCodes["A1"])
        assertEquals("ENC_SUMMARY", MemorySummaryPresetOfficial.legacyCodes["C27"])
        assertEquals("DREAM_SUMMARY", MemorySummaryPresetOfficial.legacyCodes["C36"])
        assertEquals(MemorySummaryPresetOfficial.legacyCodes, legacyCodesOf(PresetScene.MEMORY_SUMMARY))
        assertEquals(
            seed.items.map { it.item.stableCode },
            builtinOfficialSeed(PresetScene.MEMORY_SUMMARY)!!.items.map { it.item.stableCode },
        )
    }

    @Test
    fun restoringDefaultsOnAMigratedPresetAddsTheChatGroupAndKeepsCustomItems() {
        runBlocking {
            val d = IslandDatabase.build(context)
            db = d
            d.openHelper.writableDatabase
            d.presetMigrationDao().writeAll(
                OldPresetConverter.convert(listOf(PromptDefaults.preset()), null, null, 1L),
                1L,
            )
            val repo = PresetRepository(d, clock = { 2000L })
            val memory = d.presetDao().inUseOfScene(PresetScene.MEMORY_SUMMARY)!!
            val before = d.presetDao().itemsOf(memory.id).map { it.stableCode }
            assertEquals(3, before.size)
            assertFalse(before.contains("C37"))

            val customId = repo.addItem(memory.id, PresetItemDraft("我的条目", "标题", "正文", listOf("chat_summary")))!!
            assertTrue(repo.restoreProfileDefaults(memory.id))
            val after = d.presetDao().itemsOf(memory.id)
            assertEquals(listOf("A1", "C37", "C27", "C36"), after.dropLast(1).map { it.stableCode })
            assertEquals(customId, after.last().id)
            assertEquals(body("C27"), after.first { it.stableCode == "C27" }.body)
            assertEquals(body("C36"), after.first { it.stableCode == "C36" }.body)
            assertEquals(body("C37"), after.first { it.stableCode == "C37" }.body)
        }
    }

    @Test
    fun addingMissingOfficialItemsOnlyAddsTheChatGroupAndTouchesNothingElse() {
        runBlocking {
            val d = IslandDatabase.build(context)
            db = d
            d.openHelper.writableDatabase
            d.presetMigrationDao().writeAll(
                OldPresetConverter.convert(listOf(PromptDefaults.preset()), null, null, 1L),
                1L,
            )
            val repo = PresetRepository(d, clock = { 3000L })
            val memory = d.presetDao().inUseOfScene(PresetScene.MEMORY_SUMMARY)!!
            val before = d.presetDao().itemsOf(memory.id)

            assertEquals(1, repo.addMissingOfficialItems(memory.id))
            val after = d.presetDao().itemsOf(memory.id)
            assertEquals(before.size + 1, after.size)
            assertEquals("C37", after.last().stableCode)
            assertEquals("[\"chat_summary\"]", after.last().taskLimit)
            assertEquals(before.map { it.stableCode }, after.dropLast(1).map { it.stableCode })
            assertEquals(before.map { it.body }, after.dropLast(1).map { it.body })
            assertEquals(before.map { it.sortOrder }, after.dropLast(1).map { it.sortOrder })

            assertEquals(0, repo.addMissingOfficialItems(memory.id))
            assertEquals(after.size, d.presetDao().itemsOf(memory.id).size)
        }
    }

    @Test
    fun copyingOneGroupToAnotherReplacesOnlyTheTargetMainItemAndCopiesCustomItems() {
        runBlocking {
            val d = IslandDatabase.build(context)
            db = d
            d.openHelper.writableDatabase
            d.presetMigrationDao().writeAll(
                OldPresetConverter.convert(listOf(PromptDefaults.preset()), null, null, 1L),
                1L,
            )
            val repo = PresetRepository(d, clock = { 4000L })
            val memory = d.presetDao().inUseOfScene(PresetScene.MEMORY_SUMMARY)!!
            repo.addMissingOfficialItems(memory.id)
            repo.addItem(memory.id, PresetItemDraft("我的聊天条目", "标题", "自己写的", listOf("chat_summary")))!!
            val before = d.presetDao().itemsOf(memory.id)
            val dreamBefore = before.first { presetTaskLimitsOf(it) == listOf("dream_summary") && !it.deletable }

            assertTrue(repo.copyTaskGroup(memory.id, "chat_summary", "encounter_summary"))
            val after = d.presetDao().itemsOf(memory.id)
            val meet = after.first { presetTaskLimitsOf(it) == listOf("encounter_summary") && !it.deletable }
            assertEquals(body("C37"), meet.body)
            assertEquals(dreamBefore.body, after.first { it.id == dreamBefore.id }.body)
            assertEquals(
                1,
                after.count { it.deletable && it.body == "自己写的" && presetTaskLimitsOf(it) == listOf("encounter_summary") },
            )
            assertEquals(
                1,
                after.count { it.deletable && it.body == "自己写的" && presetTaskLimitsOf(it) == listOf("chat_summary") },
            )
            assertEquals(before.size + 1, after.size)

            assertFalse(repo.copyTaskGroup(memory.id, "chat_summary", "chat_summary"))
            assertFalse(repo.copyTaskGroup(memory.id, "chat_summary", "no_such_task"))
            assertEquals(after.size, d.presetDao().itemsOf(memory.id).size)
        }
    }
}
