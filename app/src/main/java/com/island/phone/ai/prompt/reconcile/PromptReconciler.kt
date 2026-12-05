package com.island.phone.ai.prompt.reconcile

import com.island.phone.ai.context.ContextBlock
import com.island.phone.ai.context.ContextBlockKind
import com.island.phone.ai.context.ContextReadResult
import com.island.phone.ai.prompt.OrderedPromptAssembler
import com.island.phone.ai.prompt.PromptAssembler
import com.island.phone.ai.prompt.PromptContext
import com.island.phone.ai.prompt.PromptHash
import com.island.phone.ai.prompt.PromptPreset
import com.island.phone.ai.prompt.PromptTask
import com.island.phone.ai.prompt.PromptVariables
import com.island.phone.ai.prompt.ReadItemCodes
import com.island.phone.ai.prompt.StickerSet
import com.island.phone.ai.prompt.WordLimit
import com.island.phone.ai.prompt.WordVar
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetScene
import com.island.phone.data.preset.OldPresetConverter

// 差在哪一类
enum class ReconcileKind(val label: String) {
    ONLY_OLD("只有旧版有"),
    ONLY_NEW("只有新版有"),
    ORDER("顺序不同"),
    TITLE("标题不同"),
    TEXT("内容不同"),
}

// 一处差异。expected 为真表示这是迁移时就定好的变化（记忆总结工具只留世界书最高和总结任务），不算问题
class ReconcileDiff(
    val kind: ReconcileKind,
    val itemName: String,
    val detail: String,
    val expected: Boolean,
) {
    val signature: String get() = kind.name + ":" + itemName
}

enum class CaseStatus { SAME, EXPECTED, DIFFERENT }

// 一组对账：一套预设 × 一个任务 × 单人或群聊的名字写法 × 带不带资料
class ReconcileCase(
    val presetName: String,
    val scene: String,
    val taskLabel: String,
    val group: Boolean,
    val withData: Boolean,
    val oldHash: String,
    val newHash: String,
    val diffs: List<ReconcileDiff>,
) {
    val status: CaseStatus
        get() = when {
            oldHash == newHash -> CaseStatus.SAME
            diffs.isNotEmpty() && diffs.all { it.expected } -> CaseStatus.EXPECTED
            else -> CaseStatus.DIFFERENT
        }

    val label: String
        get() = presetName + "·" + taskLabel + "（" + (if (group) "群聊" else "单人") + "，" + (if (withData) "带资料" else "不带资料") + "）"
}

class ReconcileReport(val cases: List<ReconcileCase>) {
    val same: List<ReconcileCase> get() = cases.filter { it.status == CaseStatus.SAME }
    val expected: List<ReconcileCase> get() = cases.filter { it.status == CaseStatus.EXPECTED }
    val different: List<ReconcileCase> get() = cases.filter { it.status == CaseStatus.DIFFERENT }

    // 没有任何没说法的差异，才算对账通过
    val allClear: Boolean get() = different.isEmpty()

    fun message(limit: Int = 8): String {
        val sb = StringBuilder()
        sb.append("共对了 ").append(cases.size).append(" 组，一模一样 ").append(same.size).append(" 组")
        if (expected.isNotEmpty()) sb.append("，已知的变化 ").append(expected.size).append(" 组")
        sb.append("，有差异 ").append(different.size).append(" 组")
        if (different.isEmpty()) {
            sb.append("\n\n全部通过")
            return sb.toString()
        }
        val groups = different.groupBy { c -> c.presetName + "|" + c.diffs.joinToString(",") { it.signature } }
        var shown = 0
        for ((_, list) in groups) {
            if (shown >= limit) break
            shown++
            val first = list.first()
            sb.append("\n\n").append(first.label)
            if (list.size > 1) sb.append("，另有 ").append(list.size - 1).append(" 组同样的")
            first.diffs.filter { !it.expected }.take(3).forEach { d ->
                sb.append("\n").append(d.kind.label).append("：").append(d.itemName)
                if (d.detail.isNotEmpty()) sb.append("，").append(d.detail)
            }
        }
        if (groups.size > shown) sb.append("\n\n还有 ").append(groups.size - shown).append(" 类差异没有列出")
        return sb.toString()
    }
}

// 新旧拼装对账：同一套旧预设，旧版按 A、B、C 分组拼一遍，新版换成条目按排序值拼一遍，逐字对比。
// 新版用的条目就是旧预设迁移时转出来的那一份，所以两边条目完全相同，差的只可能是顺序和拼法。
// 每个任务拼四次：单人名字写法 / 群聊名字写法，各自带资料 / 不带资料
object PromptReconciler {

    private val SAMPLE_LIMIT = WordLimit(100, 300)

    fun run(presets: List<PromptPreset>): ReconcileReport =
        ReconcileReport(presets.flatMap { runPreset(it) })

    fun runPreset(preset: PromptPreset): List<ReconcileCase> {
        val seeds = OldPresetConverter.convert(listOf(preset), preset.id, preset.id, 0L)
        val cases = ArrayList<ReconcileCase>()
        for (task in PromptTask.values()) {
            val scene = OldPresetConverter.sceneOfTask(task.key) ?: continue
            // 这套旧预设里没有这个场景（没人给它写过任务条目），就没有可对的新版
            val seed = seeds.firstOrNull { it.profile.scene == scene } ?: continue
            val items = seed.items.mapIndexed { index, s -> s.item.copy(id = (index + 1).toLong()) }
            for (group in listOf(false, true)) {
                for (withData in listOf(true, false)) {
                    cases.add(compare(preset, items, task, scene, group, withData))
                }
            }
        }
        return cases
    }

    private class Entry(val name: String, val title: String, val body: String)

    private fun compare(
        preset: PromptPreset,
        items: List<PresetItemEntity>,
        task: PromptTask,
        scene: String,
        group: Boolean,
        withData: Boolean,
    ): ReconcileCase {
        val context = PromptContext("小岛", "我", group)
        val oldBlocks = if (withData) PromptAssembler.sampleBlocks() else emptyMap()
        val limits = if (withData) WordVar.values().associate { it.id to SAMPLE_LIMIT } else emptyMap()
        val stickers = if (withData) PromptAssembler.sampleStickers() else StickerSet.NONE

        val old = PromptAssembler.assemble(preset, oldBlocks, task, limits, context, null, stickers)
        val new = OrderedPromptAssembler.assemble(items, readResult(withData), task.key, context, null, stickers, "")

        val oldEntries = old.parts.map { Entry(preset.module(it.moduleId)?.name ?: it.moduleId, it.title, it.content) }
        val names = items.associate { it.id to it.displayName }
        val newEntries = new.items.map { Entry(names[it.itemId] ?: it.stableCode, it.title, it.content) }

        val oldText = old.text
        val newText = new.text
        val diffs = if (oldText == newText) emptyList() else diff(oldEntries, newEntries, scene)
        return ReconcileCase(
            presetName = preset.displayName,
            scene = scene,
            taskLabel = task.label,
            group = group,
            withData = withData,
            oldHash = PromptHash.sha256(oldText),
            newHash = PromptHash.sha256(newText),
            diffs = diffs,
        )
    }

    // 新版的共用读取结果：和旧版同样的示例内容，放进对应的块里
    private fun readResult(withData: Boolean): ContextReadResult {
        val blocks = ArrayList<ContextBlock>()
        if (withData) {
            for ((slot, text) in PromptAssembler.sampleBlocks()) {
                val kind = ReadItemCodes.kindsOf(slot.name)?.firstOrNull() ?: continue
                blocks.add(ContextBlock.of(kind, text, "reconcile", 0L))
            }
            for (v in WordVar.values()) {
                blocks.add(
                    ContextBlock.of(
                        ContextBlockKind.WORD_COUNT,
                        PromptVariables.sentence(v, SAMPLE_LIMIT),
                        "reconcile",
                        0L,
                        key = v.id,
                    ),
                )
            }
        }
        return ContextReadResult("reconcile", 0L, blocks)
    }

    private fun diff(old: List<Entry>, new: List<Entry>, scene: String): List<ReconcileDiff> {
        val out = ArrayList<ReconcileDiff>()
        val oldByName = LinkedHashMap<String, Entry>()
        old.forEach { if (!oldByName.containsKey(it.name)) oldByName[it.name] = it }
        val newByName = LinkedHashMap<String, Entry>()
        new.forEach { if (!newByName.containsKey(it.name)) newByName[it.name] = it }

        // 记忆总结工具按设计只留世界书最高和总结任务，旧版会多拼通用条目，这是已知的变化
        val byDesign = scene == PresetScene.MEMORY_SUMMARY
        for (name in oldByName.keys) {
            if (name !in newByName) out.add(ReconcileDiff(ReconcileKind.ONLY_OLD, name, "", byDesign))
        }
        for (name in newByName.keys) {
            if (name !in oldByName) out.add(ReconcileDiff(ReconcileKind.ONLY_NEW, name, "", false))
        }

        val oldCommon = oldByName.keys.filter { it in newByName }
        val newCommon = newByName.keys.filter { it in oldByName }
        if (oldCommon != newCommon) {
            var i = 0
            while (i < oldCommon.size && i < newCommon.size && oldCommon[i] == newCommon[i]) i++
            val a = oldCommon.getOrNull(i).orEmpty()
            val b = newCommon.getOrNull(i).orEmpty()
            out.add(ReconcileDiff(ReconcileKind.ORDER, a, "第 " + (i + 1) + " 位，旧版是「" + a + "」，新版是「" + b + "」", false))
        }

        for (name in oldCommon) {
            val a = oldByName[name] ?: continue
            val b = newByName[name] ?: continue
            if (a.title != b.title) {
                out.add(ReconcileDiff(ReconcileKind.TITLE, name, "旧版「" + a.title + "」，新版「" + b.title + "」", false))
            } else if (a.body != b.body) {
                out.add(ReconcileDiff(ReconcileKind.TEXT, name, excerpt(a.body, b.body), false))
            }
        }

        if (out.isEmpty()) {
            // 条目都对得上、文字却不一样：留一条说明，不让它悄悄过去
            out.add(ReconcileDiff(ReconcileKind.TEXT, "整段", "条目一一对得上，但拼出来的整段不同", false))
        }
        return out
    }

    private fun excerpt(a: String, b: String): String {
        var i = 0
        val n = minOf(a.length, b.length)
        while (i < n && a[i] == b[i]) i++
        val start = i
        fun cut(s: String): String = if (start >= s.length) "（到这里结束）" else s.substring(start, minOf(s.length, start + 16))
        return "从第 " + (start + 1) + " 个字开始不同，旧版是「" + cut(a) + "」，新版是「" + cut(b) + "」"
    }
}
