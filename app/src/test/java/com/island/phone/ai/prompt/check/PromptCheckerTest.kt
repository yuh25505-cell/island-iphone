package com.island.phone.ai.prompt.check

import com.island.phone.ai.context.ContextBlock
import com.island.phone.ai.context.ContextBlockKind
import com.island.phone.ai.context.ContextReadResult
import com.island.phone.ai.context.SkipReason
import com.island.phone.ai.prompt.OrderedPromptAssembler
import com.island.phone.data.db.preset.MountOwner
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetItemSource
import com.island.phone.data.db.preset.PresetItemTag
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.db.preset.PresetWorldbookSlot
import com.island.phone.data.db.preset.WorldbookMountEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 九项检查，每一项都有一个故意触发的用例，再加一个什么问题都没有的用例
class PromptCheckerTest {

    private fun item(
        code: String,
        body: String,
        sort: Long,
        id: Long = sort,
        source: Int = PresetItemSource.FIXED_TEXT,
        enabled: Boolean = true,
        tag: Int = PresetItemTag.GENERAL,
        tasks: String = "[]",
    ) = PresetItemEntity(
        id = id, presetId = 1, stableCode = code, displayName = code, promptTitle = "",
        contentSource = source, body = body, sortOrder = sort, itemTag = tag, taskLimit = tasks, enabled = enabled,
    )

    private fun block(kind: ContextBlockKind, text: String, key: String = "", owner: Long? = null) =
        ContextBlock.of(kind, text, "test", 0L, key = key, ownerCharacterId = owner)

    private fun skippedBlock(kind: ContextBlockKind, reason: SkipReason) = ContextBlock.skipped(kind, reason)

    private fun result(vararg blocks: ContextBlock) = ContextReadResult("r", 0L, blocks.toList())

    private fun mount(slot: Int, scene: String = PresetScene.CHAT, ownerType: Int = MountOwner.SCENE, ownerId: Long = 0, enabled: Boolean = true) =
        WorldbookMountEntity(scene = scene, ownerType = ownerType, ownerId = ownerId, slot = slot, worldbookId = 1, enabled = enabled)

    private fun check(
        items: List<PresetItemEntity>,
        read: ContextReadResult = result(),
        scene: String = PresetScene.CHAT,
        task: String? = "chat",
        chars: Set<Long> = setOf(1L),
        mounts: List<WorldbookMountEntity> = emptyList(),
    ): PromptCheckReport {
        val prompt = OrderedPromptAssembler.assemble(items, read, task)
        return PromptChecker.check(PromptCheckInput(items, read, prompt, scene, task, chars, null, mounts))
    }

    private fun kinds(r: PromptCheckReport) = r.issues.map { it.kind }

    private val readChar = item("CHARACTER", "", 1000, source = PresetItemSource.DYNAMIC_READ, tag = PresetItemTag.READ)

    @Test
    fun aCleanPromptHasNoIssues() {
        val items = listOf(
            readChar,
            item("FORMAT", "格式", 2000, source = PresetItemSource.TASK_TEMPLATE, tag = PresetItemTag.TASK),
        )
        val report = check(items, result(block(ContextBlockKind.CHARACTER, "名字：阿远", owner = 1)))
        assertTrue(report.issues.isEmpty())
        assertTrue(report.canSend)
    }

    // 1. 重复的块
    @Test
    fun sameBlockReadTwiceIsReported() {
        val report = check(
            listOf(readChar),
            result(
                block(ContextBlockKind.CHARACTER, "名字：阿远", owner = 1),
                block(ContextBlockKind.CHARACTER, "名字：阿远，又一份", owner = 1),
            ),
        )
        assertEquals(listOf(CheckKind.DUPLICATE_BLOCK), kinds(report))
        assertEquals("CHARACTER", report.issues.single().stableCode)
    }

    @Test
    fun twoDifferentBlocksWithIdenticalTextAreReported() {
        val items = listOf(
            item("WORLD_BEFORE", "", 1000, source = PresetItemSource.WORLDBOOK_SLOT),
            item("WORLD_AFTER", "", 2000, source = PresetItemSource.WORLDBOOK_SLOT),
        )
        val report = check(
            items,
            result(
                block(ContextBlockKind.WORLDBOOK_BEFORE, "同一段设定"),
                block(ContextBlockKind.WORLDBOOK_AFTER, "同一段设定"),
            ),
        )
        assertEquals(listOf(CheckKind.DUPLICATE_BLOCK), kinds(report))
    }

    @Test
    fun groupMembersWithTheirOwnKeysAreNotDuplicates() {
        val report = check(
            listOf(readChar),
            result(
                block(ContextBlockKind.CHARACTER, "名字：阿远", key = "1", owner = 1),
                block(ContextBlockKind.CHARACTER, "名字：小林", key = "2", owner = 2),
            ),
            chars = setOf(1L, 2L),
        )
        assertTrue(report.issues.isEmpty())
    }

    // 2. 缺失的资料
    @Test
    fun missingCharacterDataIsReported() {
        val report = check(listOf(readChar), result())
        assertEquals(listOf(CheckKind.MISSING_DATA), kinds(report))
    }

    @Test
    fun failedReadOfAnyKindIsReported() {
        val items = listOf(item("STATE", "", 1000, source = PresetItemSource.DYNAMIC_READ))
        val report = check(items, result(skippedBlock(ContextBlockKind.CURRENT_STATE, SkipReason.FAILED)))
        assertEquals(listOf(CheckKind.MISSING_DATA), kinds(report))
    }

    @Test
    fun noPermissionToReadIsReported() {
        val items = listOf(item("MEMORY", "", 1000, source = PresetItemSource.DYNAMIC_READ))
        val report = check(items, result(skippedBlock(ContextBlockKind.SUMMARY_MEMORY, SkipReason.NOT_ALLOWED)))
        assertEquals(listOf(CheckKind.MISSING_DATA), kinds(report))
    }

    @Test
    fun switchedOffOrEmptyOptionalDataIsNotReported() {
        val items = listOf(item("MEMORY", "", 1000, source = PresetItemSource.DYNAMIC_READ))
        assertTrue(check(items, result(skippedBlock(ContextBlockKind.SUMMARY_MEMORY, SkipReason.SWITCHED_OFF))).issues.isEmpty())
        assertTrue(check(items, result(skippedBlock(ContextBlockKind.SUMMARY_MEMORY, SkipReason.EMPTY))).issues.isEmpty())
    }

    @Test
    fun readItemThatKnowsNothingAboutWhatToReadIsReported() {
        val report = check(listOf(item("custom_x", "说明", 1000, source = PresetItemSource.DYNAMIC_READ)))
        assertEquals(listOf(CheckKind.MISSING_DATA), kinds(report))
    }

    // 3. 跨角色泄漏
    @Test
    fun anotherCharactersBlockIsALeak() {
        val report = check(listOf(readChar), result(block(ContextBlockKind.CHARACTER, "名字：小林", owner = 2)), chars = setOf(1L))
        assertEquals(listOf(CheckKind.CROSS_CHARACTER), kinds(report))
        assertTrue(report.issues.single().detail.contains("2"))
    }

    @Test
    fun everyGroupMemberIsAllowed() {
        val report = check(listOf(readChar), result(block(ContextBlockKind.CHARACTER, "名字：小林", owner = 2)), chars = setOf(1L, 2L))
        assertFalse(kinds(report).contains(CheckKind.CROSS_CHARACTER))
    }

    // 4. 世界书挂载不合法（会拦住发送）
    @Test
    fun toolTaskWithBeforeMiddleAfterMountsIsBlocked() {
        for (slot in listOf(PresetWorldbookSlot.BEFORE, PresetWorldbookSlot.MIDDLE, PresetWorldbookSlot.AFTER)) {
            val report = check(
                listOf(item("WORLD_TOP", "", 1000, source = PresetItemSource.WORLDBOOK_SLOT)),
                scene = PresetScene.MEMORY_SUMMARY,
                task = "chat_summary",
                mounts = listOf(mount(slot, scene = PresetScene.MEMORY_SUMMARY)),
            )
            assertFalse(report.canSend)
            assertEquals(1, report.blocking.size)
            assertEquals(CheckKind.ILLEGAL_MOUNT, report.blocking.single().kind)
        }
    }

    @Test
    fun toolTaskWithOnlyHighestMountIsFine() {
        val report = check(
            listOf(item("WORLD_TOP", "", 1000, source = PresetItemSource.WORLDBOOK_SLOT)),
            scene = PresetScene.MEMORY_SUMMARY,
            task = "chat_summary",
            mounts = listOf(mount(PresetWorldbookSlot.HIGHEST, scene = PresetScene.MEMORY_SUMMARY)),
        )
        assertTrue(report.canSend)
        assertFalse(kinds(report).contains(CheckKind.ILLEGAL_MOUNT))
    }

    @Test
    fun disabledOrOtherSceneMountsAreIgnoredByTheMountCheck() {
        val report = check(
            listOf(item("WORLD_TOP", "", 1000, source = PresetItemSource.WORLDBOOK_SLOT)),
            scene = PresetScene.MEMORY_SUMMARY,
            task = "chat_summary",
            mounts = listOf(
                mount(PresetWorldbookSlot.BEFORE, scene = PresetScene.MEMORY_SUMMARY, enabled = false),
                mount(PresetWorldbookSlot.BEFORE, scene = PresetScene.CHAT),
            ),
        )
        assertTrue(report.canSend)
    }

    @Test
    fun normalChatMayMountEveryPosition() {
        val items = listOf(
            item("WORLD_TOP", "", 1000, source = PresetItemSource.WORLDBOOK_SLOT),
            item("WORLD_BEFORE", "", 2000, source = PresetItemSource.WORLDBOOK_SLOT),
            item("WORLD_MIDDLE", "", 3000, source = PresetItemSource.WORLDBOOK_SLOT),
            item("WORLD_AFTER", "", 4000, source = PresetItemSource.WORLDBOOK_SLOT),
        )
        val report = check(items, mounts = listOf(0, 1, 2, 3).map { mount(it) })
        assertTrue(report.canSend)
        assertTrue(report.issues.isEmpty())
    }

    // 5. 输出格式没放在最后
    @Test
    fun formatInTheMiddleIsReportedButNotBlocked() {
        val items = listOf(
            item("FORMAT", "格式", 1000, source = PresetItemSource.TASK_TEMPLATE, tag = PresetItemTag.TASK),
            item("STYLE", "文风", 2000),
        )
        val report = check(items)
        assertEquals(listOf(CheckKind.FORMAT_NOT_LAST), kinds(report))
        assertEquals("FORMAT", report.issues.single().stableCode)
        assertTrue(report.canSend)
    }

    // 6. 最高世界书已不在首位
    @Test
    fun highestWorldbookMovedAwayFromTheFrontIsReported() {
        val items = listOf(
            item("STYLE", "文风", 1000),
            item("WORLD_TOP", "", 2000, source = PresetItemSource.WORLDBOOK_SLOT),
        )
        val report = check(items, result(block(ContextBlockKind.WORLDBOOK_HIGHEST, "最高设定")))
        assertEquals(listOf(CheckKind.HIGHEST_NOT_FIRST), kinds(report))
        assertEquals("WORLD_TOP", report.issues.single().stableCode)
        assertTrue(report.canSend)
    }

    @Test
    fun highestWorldbookStillInFrontIsFine() {
        val items = listOf(
            item("WORLD_TOP", "", 1000, source = PresetItemSource.WORLDBOOK_SLOT),
            item("STYLE", "文风", 2000),
        )
        assertTrue(check(items, result(block(ContextBlockKind.WORLDBOOK_HIGHEST, "最高设定"))).issues.isEmpty())
    }

    @Test
    fun highestWorldbookWithNothingMountedIsNotReported() {
        val items = listOf(
            item("STYLE", "文风", 1000),
            item("WORLD_TOP", "", 2000, source = PresetItemSource.WORLDBOOK_SLOT),
        )
        assertTrue(check(items).issues.isEmpty())
    }

    // 7. 条目启用但正文为空
    @Test
    fun enabledItemWithBlankBodyIsReported() {
        val report = check(listOf(item("STYLE", "   ", 1000), item("LANG", "语言", 2000)))
        assertEquals(listOf(CheckKind.EMPTY_ENABLED), kinds(report))
        assertEquals("STYLE", report.issues.single().stableCode)
    }

    @Test
    fun disabledItemWithBlankBodyIsNotReported() {
        assertTrue(check(listOf(item("STYLE", "", 1000, enabled = false))).issues.isEmpty())
    }

    // 8. 拼完仍留着没展开的变量
    @Test
    fun leftoverVariableIsReported() {
        val report = check(listOf(item("STYLE", "你好{{没有这个变量}}", 1000)))
        assertEquals(listOf(CheckKind.UNEXPANDED_VARIABLE), kinds(report))
        assertTrue(report.issues.single().detail.contains("{{没有这个变量}}"))
    }

    @Test
    fun plainTextWithoutVariablesIsFine() {
        assertTrue(check(listOf(item("STYLE", "你好", 1000))).issues.isEmpty())
    }

    // 9. 挂载的位置对应的条目被关掉
    @Test
    fun mountInASlotWhoseItemIsOffIsReported() {
        val items = listOf(item("WORLD_MIDDLE", "", 1000, source = PresetItemSource.WORLDBOOK_SLOT, enabled = false))
        val report = check(items, mounts = listOf(mount(PresetWorldbookSlot.MIDDLE)))
        assertEquals(listOf(CheckKind.MOUNT_SLOT_OFF), kinds(report))
        assertEquals("WORLD_MIDDLE", report.issues.single().stableCode)
        assertTrue(report.canSend)
    }

    @Test
    fun mountInASlotThePresetDoesNotHaveIsReported() {
        val report = check(listOf(item("STYLE", "文风", 1000)), mounts = listOf(mount(PresetWorldbookSlot.AFTER)))
        assertEquals(listOf(CheckKind.MOUNT_SLOT_OFF), kinds(report))
        assertEquals(null, report.issues.single().itemId)
    }

    @Test
    fun mountInASlotWhoseItemIsOnIsFine() {
        val items = listOf(item("WORLD_MIDDLE", "", 1000, source = PresetItemSource.WORLDBOOK_SLOT))
        assertTrue(check(items, mounts = listOf(mount(PresetWorldbookSlot.MIDDLE))).issues.isEmpty())
    }

    @Test
    fun characterMountOfSomeoneElseIsIgnored() {
        val items = listOf(item("WORLD_MIDDLE", "", 1000, source = PresetItemSource.WORLDBOOK_SLOT, enabled = false))
        val report = check(
            items,
            chars = setOf(1L),
            mounts = listOf(mount(PresetWorldbookSlot.MIDDLE, ownerType = MountOwner.CHARACTER, ownerId = 2)),
        )
        assertTrue(report.issues.isEmpty())
    }

    // 只有挂载不合法拦截，其余只提醒
    @Test
    fun onlyTheIllegalMountBlocksSending() {
        val items = listOf(
            item("FORMAT", "格式", 1000, source = PresetItemSource.TASK_TEMPLATE, tag = PresetItemTag.TASK),
            item("STYLE", "文风", 2000),
        )
        val report = check(
            items,
            scene = PresetScene.MEMORY_SUMMARY,
            task = "chat_summary",
            mounts = listOf(mount(PresetWorldbookSlot.MIDDLE, scene = PresetScene.MEMORY_SUMMARY)),
        )
        assertEquals(1, report.blocking.size)
        assertTrue(report.warnings.any { it.kind == CheckKind.FORMAT_NOT_LAST })
        assertFalse(report.canSend)
    }
}
