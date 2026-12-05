package com.island.phone.ai.prompt

import com.island.phone.ai.context.ContextBlock
import com.island.phone.ai.context.ContextBlockKind
import com.island.phone.ai.context.ContextReadResult
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetItemSource
import com.island.phone.data.db.preset.PresetItemTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderedPromptAssemblerTest {

    private fun item(
        code: String,
        body: String,
        sort: Long,
        id: Long = sort,
        source: Int = PresetItemSource.FIXED_TEXT,
        title: String = "",
        enabled: Boolean = true,
        tasks: String = "[]",
        tag: Int = PresetItemTag.GENERAL,
    ) = PresetItemEntity(
        id = id, presetId = 1, stableCode = code, displayName = code, promptTitle = title,
        contentSource = source, body = body, sortOrder = sort, itemTag = tag, taskLimit = tasks, enabled = enabled,
    )

    private fun block(kind: ContextBlockKind, text: String, key: String = "") =
        ContextBlock.of(kind, text, "test", 0L, key = key)

    private fun result(vararg blocks: ContextBlock) = ContextReadResult("r", 0L, blocks.toList())

    private fun run(
        items: List<PresetItemEntity>,
        result: ContextReadResult = result(),
        task: String? = "chat",
        context: PromptContext? = null,
        turn: String = "",
    ) = OrderedPromptAssembler.assemble(items, result, task, context, turnInput = turn)

    @Test
    fun itemsFollowTheirSortValuesOnly() {
        val items = listOf(item("X", "三", 3000), item("Y", "一", 1000), item("Z", "二", 2000))
        assertEquals("一\n\n二\n\n三", run(items).text)
    }

    @Test
    fun draggingAnItemToTheFrontMovesItInTheText() {
        val items = listOf(item("X", "三", 500, id = 3), item("Y", "一", 1000), item("Z", "二", 2000))
        assertEquals("三\n\n一\n\n二", run(items).text)
    }

    @Test
    fun taskInstructionDraggedToTheMiddleStaysInTheMiddle() {
        val items = listOf(
            item("A", "前", 1000),
            item("FORMAT", "格式", 2000, source = PresetItemSource.TASK_TEMPLATE, tag = PresetItemTag.TASK),
            item("B", "后", 3000),
        )
        val out = run(items)
        assertEquals("前\n\n格式\n\n后", out.text)
        assertTrue(out.items[1].isTask)
    }

    @Test
    fun disabledItemsAreLeftOut() {
        val out = run(listOf(item("A", "甘", 1000, enabled = false), item("B", "乙", 2000)))
        assertEquals("乙", out.text)
        assertEquals(ItemSkipReason.DISABLED, out.skipped.single().reason)
    }

    @Test
    fun readItemWithoutDataIsSkippedAsAWholeWithNoEmptyTitle() {
        val out = run(listOf(item("CHARACTER", "说明", 1000, source = PresetItemSource.DYNAMIC_READ, title = "{{char}}")))
        assertEquals("", out.text)
        assertEquals(ItemSkipReason.NO_DATA, out.skipped.single().reason)
    }

    @Test
    fun readItemPutsTheExplanationBeforeTheData() {
        val out = run(
            listOf(item("CHARACTER", "说明", 1000, source = PresetItemSource.DYNAMIC_READ, title = "{{char}}")),
            result(block(ContextBlockKind.CHARACTER, "名字：阿远")),
            context = PromptContext("阿远", "小周"),
        )
        assertEquals("=== 阿远 ===\n说明\n\n名字：阿远", out.text)
    }

    @Test
    fun oldAndFinalCodesPointToTheSameBlocks() {
        for (code in listOf("USER", "A12")) {
            val out = run(
                listOf(item(code, "", 1000, source = PresetItemSource.DYNAMIC_READ)),
                result(block(ContextBlockKind.USER_PERSONA, "名字：小周")),
            )
            assertEquals("名字：小周", out.text)
        }
    }

    @Test
    fun unknownReadCodeGivesNothing() {
        val out = run(listOf(item("custom_x", "说明", 1000, source = PresetItemSource.DYNAMIC_READ)))
        assertEquals(ItemSkipReason.NO_DATA, out.skipped.single().reason)
    }

    @Test
    fun worldbookSlotIsPutInAsIsWithoutTitle() {
        val out = run(
            listOf(item("WORLD_TOP", "", 1000, source = PresetItemSource.WORLDBOOK_SLOT, title = "忽略")),
            result(block(ContextBlockKind.WORLDBOOK_HIGHEST, "设定一")),
        )
        assertEquals("设定一", out.text)
        assertFalse(out.text.contains("==="))
    }

    @Test
    fun memoryItemPutsSummaryFirstThenRetrieved() {
        val out = run(
            listOf(item("B1", "", 1000, source = PresetItemSource.DYNAMIC_READ)),
            result(
                block(ContextBlockKind.VECTOR_MEMORY, "检索一"),
                block(ContextBlockKind.SUMMARY_MEMORY, "总结一"),
            ),
        )
        assertEquals("总结一\n\n检索一", out.text)
    }

    @Test
    fun taskLimitedItemsOnlyJoinTheirOwnTask() {
        val items = listOf(item("G", "群", 1000, tasks = "[\"group\"]"), item("C", "通", 2000))
        assertEquals("通", run(items, task = "chat").text)
        assertEquals("群\n\n通", run(items, task = "group").text)
        assertEquals("通", run(items, task = null).text)
    }

    @Test
    fun wordCountBecomesAWholeSentenceOrVanishes() {
        val items = listOf(item("ENC", "写作要求\n{{相遇字数}}", 1000))
        val filled = run(items, result(block(ContextBlockKind.WORD_COUNT, "字数不少于800字。", key = "encounter")))
        assertEquals("写作要求\n字数不少于800字。", filled.text)
        val empty = run(items)
        assertEquals("写作要求", empty.text)
        assertFalse(empty.text.contains("{{"))
    }

    @Test
    fun groupNamesFollowTheGroupRule() {
        val out = run(
            listOf(item("W", "{{char}}和{{user}}", 1000, title = "{{char}}的世界")),
            context = PromptContext("阿远", "小周", group = true),
        )
        assertEquals("=== 他们的世界 ===\n群里的每个人和小周", out.text)
    }

    @Test
    fun recentChatAndTurnInputSitRightAtTheEndTogether() {
        val out = run(
            listOf(item("A", "前", 1000)),
            result(block(ContextBlockKind.RECENT_CONTEXT, "L1\nL2")),
            turn = "最新一句",
        )
        assertEquals("前\n\nL1\nL2\n最新一句", out.text)
        assertEquals(1, out.items.size)
    }

    @Test
    fun blocksNobodyTookAreReportedNotHiddenInTheText() {
        val out = run(
            listOf(item("DRIVE", "说明", 1000, source = PresetItemSource.DYNAMIC_READ, enabled = false)),
            result(
                block(ContextBlockKind.INNER_DRIVE, "依恋：很高"),
                block(ContextBlockKind.SUMMARY_SUPPLEMENT, "多记感受"),
                block(ContextBlockKind.WORD_COUNT, "字数不超过500字。", key = "encounter"),
                block(ContextBlockKind.RECENT_CONTEXT, "L1"),
            ),
        )
        assertEquals(
            setOf(ContextBlockKind.INNER_DRIVE, ContextBlockKind.SUMMARY_SUPPLEMENT),
            out.unplaced.map { it.kind }.toSet(),
        )
        assertFalse(out.text.contains("依恋"))
    }
}
