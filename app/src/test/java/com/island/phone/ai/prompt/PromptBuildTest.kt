package com.island.phone.ai.prompt

import com.island.phone.ai.context.ContextBlock
import com.island.phone.ai.context.ContextBlockKind
import com.island.phone.ai.context.ContextReadResult
import com.island.phone.ai.context.RecallReceipt
import com.island.phone.data.db.preset.MountOwner
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetItemSource
import com.island.phone.data.db.preset.PresetItemTag
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetWorldbookSlot
import com.island.phone.data.db.preset.WorldbookMountEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptBuildTest {

    private fun item(
        code: String,
        body: String,
        sort: Long,
        name: String = code,
        source: Int = PresetItemSource.FIXED_TEXT,
        tag: Int = PresetItemTag.GENERAL,
    ) = PresetItemEntity(
        id = sort, presetId = 1, stableCode = code, displayName = name, promptTitle = "",
        contentSource = source, body = body, sortOrder = sort, itemTag = tag,
    )

    private fun result(vararg blocks: ContextBlock) = ContextReadResult("r", 0L, blocks.toList())

    private fun build(
        items: List<PresetItemEntity>,
        read: ContextReadResult = result(),
        turn: String = "",
        scene: String = PresetScene.CHAT,
        task: String = "chat",
        mounts: List<WorldbookMountEntity> = emptyList(),
    ) = PromptBuilder.build(items, read, task, scene, setOf(1L), mounts = mounts, turnInput = turn)

    private val threeItems = listOf(
        item("A", "甲", 1000, name = "甲条"),
        item("B", "乙", 2000, name = "乙条"),
        item("C", "丙", 3000, name = "丙条"),
    )

    @Test
    fun segmentsJoinedAreExactlyTheFinalText() {
        val b = build(
            threeItems,
            result(ContextBlock.of(ContextBlockKind.RECENT_CONTEXT, "L1\nL2", "t", 0L)),
            turn = "最新一句",
        )
        assertEquals(b.text, b.segments.joinToString("\n\n") { it.text })
    }

    @Test
    fun previewAndSendShareTheSameTextAndHash() {
        val preview = build(threeItems, turn = "你好")
        val send = build(threeItems, turn = "你好")
        assertEquals(preview.text, send.text)
        assertEquals(preview.hash, send.hash)
        assertEquals(PromptHash.sha256(preview.text), preview.hash)
    }

    @Test
    fun draggingAnItemChangesTheOrderAndTheHash() {
        val before = build(threeItems)
        val dragged = listOf(
            threeItems[0].copy(sortOrder = 3500),
            threeItems[1],
            threeItems[2],
        )
        val after = build(dragged)
        assertEquals(listOf("A", "B", "C"), before.segments.map { it.code })
        assertEquals(listOf("B", "C", "A"), after.segments.map { it.code })
        assertNotEquals(before.hash, after.hash)
    }

    @Test
    fun segmentsCarryTheDisplayNames() {
        val b = build(threeItems)
        assertEquals(listOf("甲条", "乙条", "丙条"), b.segments.map { it.name })
    }

    @Test
    fun tailBecomesTheLastSegment() {
        val b = build(
            threeItems,
            result(ContextBlock.of(ContextBlockKind.RECENT_CONTEXT, "L1", "t", 0L)),
            turn = "最新一句",
        )
        val last = b.segments.last()
        assertEquals(PromptSegment.TAIL_CODE, last.code)
        assertEquals("L1\n最新一句", last.text)
        assertEquals(4, b.segments.size)
    }

    @Test
    fun noTailMeansNoTailSegment() {
        assertEquals(3, build(threeItems).segments.size)
    }

    @Test
    fun taskItemIsMarkedInItsSegment() {
        val items = listOf(
            item("A", "甲", 1000),
            item("FORMAT", "格式", 2000, source = PresetItemSource.TASK_TEMPLATE, tag = PresetItemTag.TASK),
        )
        val b = build(items)
        assertFalse(b.segments[0].isTask)
        assertTrue(b.segments[1].isTask)
    }

    @Test
    fun receiptIdComesFromTheMemoryBlock() {
        val items = listOf(item("B1", "", 1000, source = PresetItemSource.DYNAMIC_READ))
        val read = result(
            ContextBlock.of(
                ContextBlockKind.VECTOR_MEMORY, "检索到的事", "t", 0L,
                receipt = RecallReceipt("req-9", emptyList(), 0L),
            ),
        )
        assertEquals("req-9", build(items, read).receiptRequestId)
        assertNull(build(threeItems).receiptRequestId)
    }

    @Test
    fun reportIsPartOfTheBuildAndCanBlockSending() {
        assertTrue(build(threeItems).canSend)
        val illegal = WorldbookMountEntity(
            scene = PresetScene.MEMORY_SUMMARY, ownerType = MountOwner.SCENE, ownerId = 0,
            slot = PresetWorldbookSlot.MIDDLE, worldbookId = 1,
        )
        val blocked = build(threeItems, scene = PresetScene.MEMORY_SUMMARY, task = "chat_summary", mounts = listOf(illegal))
        assertFalse(blocked.canSend)
    }

    @Test
    fun sha256MatchesTheKnownValue() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            PromptHash.sha256("abc"),
        )
    }

    // 总纲验收：预览文本和快照里的最终文本逐字相同（用哈希比对）
    @Test
    fun snapshotRoundTripKeepsTheFinalTextIdentical() {
        val b = build(
            threeItems,
            result(ContextBlock.of(ContextBlockKind.RECENT_CONTEXT, "他说：\"你好\"\n她说：嗯", "t", 0L)),
            turn = "最新一句",
        )
        val restored = SnapshotCodec.decode(SnapshotCodec.encode(b.segments))
        val joined = restored.joinToString("\n\n") { it.text }
        assertEquals(b.text, joined)
        assertEquals(b.hash, PromptHash.sha256(joined))
    }
}
