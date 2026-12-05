package com.island.phone.ai.prompt.check

import com.island.phone.ai.context.ContextBlock
import com.island.phone.ai.context.ContextBlockKind
import com.island.phone.ai.context.ContextScenes
import com.island.phone.ai.context.SkipReason
import com.island.phone.ai.prompt.ReadItemCodes
import com.island.phone.ai.prompt.ItemSkipReason
import com.island.phone.data.db.preset.MountOwner
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetItemSource
import com.island.phone.data.db.preset.PresetWorldbookSlot
import com.island.phone.data.db.preset.WorldbookMountEntity

// 体检：输入是拼装结果，输出是一串提示。纯计算，不碰界面和数据库。
// 只有「世界书挂载不合法」在发送前拦截，其余只提醒，不拦截，也不暗中改顺序
object PromptChecker {

    // 这两类资料没有就一定是出问题了；别的资料（记忆、状态……）没有可能只是还没攒到
    private val CORE_KINDS = setOf(ContextBlockKind.CHARACTER, ContextBlockKind.USER_PERSONA)

    private val VARIABLE = Regex("""\{\{[^{}\n]{1,40}\}\}""")
    private val TASK_NAME = Regex(""""([^"]*)"""")

    fun check(input: PromptCheckInput): PromptCheckReport {
        val issues = ArrayList<CheckIssue>()
        issues.addAll(duplicateBlocks(input))
        issues.addAll(missingData(input))
        issues.addAll(crossCharacter(input))
        issues.addAll(illegalMounts(input))
        issues.addAll(formatNotLast(input))
        issues.addAll(highestNotFirst(input))
        issues.addAll(emptyEnabled(input))
        issues.addAll(unexpandedVariables(input))
        issues.addAll(mountSlotOff(input))
        return PromptCheckReport(issues)
    }

    // 1. 重复的块
    private fun duplicateBlocks(input: PromptCheckInput): List<CheckIssue> {
        val out = ArrayList<CheckIssue>()
        val usable = input.read.usable
        for ((k, list) in usable.groupBy { it.kind to it.key }) {
            if (list.size > 1) {
                out.add(CheckIssue(CheckKind.DUPLICATE_BLOCK, null, null, "${label(k.first)}被读了 ${list.size} 次").withItem(readItemOf(input, k.first)))
            }
        }
        val seen = HashMap<String, ContextBlock>()
        val reported = HashSet<String>()
        for (b in usable) {
            if (b.kind == ContextBlockKind.WORD_COUNT) continue
            val text = b.text.trim()
            val first = seen[text]
            if (first == null) {
                seen[text] = b
                continue
            }
            // 同一类同一块读了两次，上面已经报过了
            if (first.kind == b.kind && first.key == b.key) continue
            if (reported.add(text)) {
                out.add(CheckIssue(CheckKind.DUPLICATE_BLOCK, null, null, "${label(first.kind)}和${label(b.kind)}的内容一模一样").withItem(readItemOf(input, b.kind)))
            }
        }
        return out
    }

    // 2. 缺失的资料：读取类条目开着，却没有内容可拼
    private fun missingData(input: PromptCheckInput): List<CheckIssue> {
        val out = ArrayList<CheckIssue>()
        for (skip in input.prompt.skipped) {
            if (skip.reason != ItemSkipReason.NO_DATA) continue
            val item = input.items.firstOrNull { it.id == skip.itemId } ?: continue
            if (item.contentSource != PresetItemSource.DYNAMIC_READ) continue
            val kinds = ReadItemCodes.kindsOf(item.stableCode)
            if (kinds == null) {
                out.add(CheckIssue(CheckKind.MISSING_DATA, item.id, item.stableCode, "「${item.displayName}」不知道要读哪类资料"))
                continue
            }
            val blocks = input.read.blocks.filter { it.kind in kinds }
            val broken = blocks.any { it.skipReason == SkipReason.FAILED || it.skipReason == SkipReason.NOT_ALLOWED }
            val core = kinds.any { it in CORE_KINDS }
            // 这个场景本来就不读、或者开关关了，不算缺失
            val onPurpose = blocks.isNotEmpty() &&
                blocks.all { it.skipReason == SkipReason.NOT_APPLICABLE || it.skipReason == SkipReason.SWITCHED_OFF }
            if (!onPurpose && (broken || core)) {
                val why = when {
                    blocks.any { it.skipReason == SkipReason.FAILED } -> "读取出错"
                    blocks.any { it.skipReason == SkipReason.NOT_ALLOWED } -> "没有权限读"
                    else -> "没有内容"
                }
                out.add(CheckIssue(CheckKind.MISSING_DATA, item.id, item.stableCode, "「${item.displayName}」$why"))
            }
        }
        return out
    }

    // 3. 跨角色泄漏：块里的归属不是本次允许的角色
    private fun crossCharacter(input: PromptCheckInput): List<CheckIssue> {
        val out = ArrayList<CheckIssue>()
        val reported = HashSet<Triple<ContextBlockKind, String, Long>>()
        for (b in input.read.usable) {
            val owner = b.ownerCharacterId ?: continue
            if (owner in input.characterIds) continue
            if (!reported.add(Triple(b.kind, b.key, owner))) continue
            out.add(CheckIssue(CheckKind.CROSS_CHARACTER, null, null, "${label(b.kind)}里有别的角色（编号 $owner）的内容").withItem(readItemOf(input, b.kind)))
        }
        return out
    }

    // 4. 世界书挂载不合法：工具类任务只能挂「最高」。这一项会拦住发送
    private fun illegalMounts(input: PromptCheckInput): List<CheckIssue> {
        if (!isTool(input)) return emptyList()
        return applicableMounts(input)
            .filter { it.slot != PresetWorldbookSlot.HIGHEST }
            .groupBy { it.slot }
            .map { (slot, list) ->
                CheckIssue(CheckKind.ILLEGAL_MOUNT, null, null, "这个任务只能挂「最高」，却在「${slotName(slot)}」挂了 ${list.size} 本世界书")
            }
    }

    // 5. 输出格式没放在最后：最后一个任务条目后面还有别的条目
    private fun formatNotLast(input: PromptCheckInput): List<CheckIssue> {
        val built = input.prompt.items
        val lastTask = built.indexOfLast { it.isTask }
        if (lastTask < 0 || lastTask == built.lastIndex) return emptyList()
        val it = built[lastTask]
        return listOf(CheckIssue(CheckKind.FORMAT_NOT_LAST, it.itemId, it.stableCode, "输出格式没有放在最后"))
    }

    // 6. 最高世界书已不在首位：只在最高世界书真有内容时才提醒
    private fun highestNotFirst(input: PromptCheckInput): List<CheckIssue> {
        if (input.read.usable.none { it.kind == ContextBlockKind.WORLDBOOK_HIGHEST }) return emptyList()
        val inPlay = itemsInPlay(input)
        val top = inPlay.firstOrNull { slotItemOf(it, ContextBlockKind.WORLDBOOK_HIGHEST) } ?: return emptyList()
        if (inPlay.first().id == top.id) return emptyList()
        return listOf(CheckIssue(CheckKind.HIGHEST_NOT_FIRST, top.id, top.stableCode, "最高世界书已不在首位"))
    }

    // 7. 条目启用但正文为空
    private fun emptyEnabled(input: PromptCheckInput): List<CheckIssue> {
        val out = ArrayList<CheckIssue>()
        for (skip in input.prompt.skipped) {
            if (skip.reason != ItemSkipReason.EMPTY) continue
            val item = input.items.firstOrNull { it.id == skip.itemId } ?: continue
            out.add(CheckIssue(CheckKind.EMPTY_ENABLED, item.id, item.stableCode, "「${item.displayName}」开着，但正文是空的"))
        }
        return out
    }

    // 8. 拼完仍留着没展开的变量
    private fun unexpandedVariables(input: PromptCheckInput): List<CheckIssue> {
        val out = ArrayList<CheckIssue>()
        for (it in input.prompt.items) {
            val tokens = VARIABLE.findAll(it.title + "\n" + it.content).map { m -> m.value }.distinct().toList()
            if (tokens.isEmpty()) continue
            out.add(CheckIssue(CheckKind.UNEXPANDED_VARIABLE, it.itemId, it.stableCode, "还有没换掉的变量：${tokens.joinToString("、")}"))
        }
        return out
    }

    // 9. 挂载的位置在当前预设里对应的条目被关掉（或根本没有）
    private fun mountSlotOff(input: PromptCheckInput): List<CheckIssue> {
        val tool = isTool(input)
        val slots = applicableMounts(input).map { it.slot }.distinct()
            .filter { !tool || it == PresetWorldbookSlot.HIGHEST }
        val out = ArrayList<CheckIssue>()
        for (slot in slots) {
            val kind = slotKind(slot) ?: continue
            val item = input.items.firstOrNull { slotItemOf(it, kind) }
            when {
                item == null ->
                    out.add(CheckIssue(CheckKind.MOUNT_SLOT_OFF, null, null, "世界书挂在「${slotName(slot)}」，但这套预设里没有这个位置"))
                !item.enabled || !taskMatches(item, input.taskKey) ->
                    out.add(CheckIssue(CheckKind.MOUNT_SLOT_OFF, item.id, item.stableCode, "世界书挂在「${slotName(slot)}」，但这个位置的条目关着，挂的书发不出去"))
            }
        }
        return out
    }

    // 真正参与拼装的条目：开着、任务对得上，按排序值从小到大
    private fun itemsInPlay(input: PromptCheckInput): List<PresetItemEntity> =
        input.items
            .sortedWith(compareBy<PresetItemEntity>({ it.sortOrder }, { it.id }))
            .filter { it.enabled && taskMatches(it, input.taskKey) }

    private fun applicableMounts(input: PromptCheckInput): List<WorldbookMountEntity> =
        input.mounts.filter { m ->
            m.enabled && m.scene == input.scene && when (m.ownerType) {
                MountOwner.SCENE -> true
                MountOwner.CHARACTER -> m.ownerId in input.characterIds
                MountOwner.GROUP -> input.groupId != null && m.ownerId == input.groupId
                else -> false
            }
        }

    private fun isTool(input: PromptCheckInput) = ContextScenes.isTool(input.scene, input.taskKey ?: "")

    private fun taskMatches(item: PresetItemEntity, taskKey: String?): Boolean {
        val limit = TASK_NAME.findAll(item.taskLimit).map { it.groupValues[1] }.toList()
        return limit.isEmpty() || (taskKey != null && taskKey in limit)
    }

    // 这个条目是不是管某个世界书位置的条目
    private fun slotItemOf(item: PresetItemEntity, kind: ContextBlockKind): Boolean =
        item.contentSource == PresetItemSource.WORLDBOOK_SLOT &&
            ReadItemCodes.kindsOf(item.stableCode)?.contains(kind) == true

    // 哪个读取类条目负责这类块，用来把问题指到具体条目上
    private fun readItemOf(input: PromptCheckInput, kind: ContextBlockKind): PresetItemEntity? =
        input.items.firstOrNull {
            (it.contentSource == PresetItemSource.DYNAMIC_READ || it.contentSource == PresetItemSource.WORLDBOOK_SLOT) &&
                ReadItemCodes.kindsOf(it.stableCode)?.contains(kind) == true
        }

    private fun CheckIssue.withItem(item: PresetItemEntity?): CheckIssue =
        if (item == null) this else CheckIssue(kind, item.id, item.stableCode, detail)

    private fun slotKind(slot: Int): ContextBlockKind? = when (slot) {
        PresetWorldbookSlot.HIGHEST -> ContextBlockKind.WORLDBOOK_HIGHEST
        PresetWorldbookSlot.BEFORE -> ContextBlockKind.WORLDBOOK_BEFORE
        PresetWorldbookSlot.MIDDLE -> ContextBlockKind.WORLDBOOK_MIDDLE
        PresetWorldbookSlot.AFTER -> ContextBlockKind.WORLDBOOK_AFTER
        else -> null
    }

    private fun slotName(slot: Int): String = when (slot) {
        PresetWorldbookSlot.HIGHEST -> "最高"
        PresetWorldbookSlot.BEFORE -> "前"
        PresetWorldbookSlot.MIDDLE -> "中"
        PresetWorldbookSlot.AFTER -> "后"
        else -> "未知"
    }

    private fun label(kind: ContextBlockKind): String = when (kind) {
        ContextBlockKind.CHARACTER -> "角色资料"
        ContextBlockKind.USER_PERSONA -> "我的人设"
        ContextBlockKind.WORLDBOOK_HIGHEST -> "世界书（最高）"
        ContextBlockKind.WORLDBOOK_BEFORE -> "世界书（前）"
        ContextBlockKind.WORLDBOOK_MIDDLE -> "世界书（中）"
        ContextBlockKind.WORLDBOOK_AFTER -> "世界书（后）"
        ContextBlockKind.RECENT_CONTEXT -> "最近聊天"
        ContextBlockKind.SUMMARY_MEMORY -> "总结记忆"
        ContextBlockKind.VECTOR_MEMORY -> "检索到的记忆"
        ContextBlockKind.APP_DATA -> "App 数据"
        ContextBlockKind.CURRENT_STATE -> "当前状态"
        ContextBlockKind.TIME_AND_LAST_TALK -> "时间与上次对话"
        ContextBlockKind.INNER_DRIVE -> "内在驱动"
        ContextBlockKind.PLANS_AND_REMINDERS -> "计划与提醒"
        ContextBlockKind.WORD_COUNT -> "字数要求"
        ContextBlockKind.SUMMARY_SUPPLEMENT -> "总结补充"
    }
}
