package com.island.phone.ai.prompt

import com.island.phone.ai.context.ContextBlock
import com.island.phone.ai.context.ContextBlockKind
import com.island.phone.ai.context.ContextReadResult
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetItemSource
import com.island.phone.data.db.preset.PresetItemTag

// 预设条目里的「读取类」条目，对应共用读取结果里的哪些块。
// 现在条目的稳定编号是条目名（比如 CHARACTER），等 P4-4 到 P4-7 换成定稿编号（A1、A10、A11、A12、B1 到 B8），
// 两种写法这里都认，换编号时不用再改拼装代码
object ReadItemCodes {
    private val map: Map<String, List<ContextBlockKind>> = mapOf(
        "WORLD_TOP" to listOf(ContextBlockKind.WORLDBOOK_HIGHEST),
        "A1" to listOf(ContextBlockKind.WORLDBOOK_HIGHEST),
        "WORLD_BEFORE" to listOf(ContextBlockKind.WORLDBOOK_BEFORE),
        "A10" to listOf(ContextBlockKind.WORLDBOOK_BEFORE),
        "CHARACTER" to listOf(ContextBlockKind.CHARACTER),
        "A11" to listOf(ContextBlockKind.CHARACTER),
        "USER" to listOf(ContextBlockKind.USER_PERSONA),
        "A12" to listOf(ContextBlockKind.USER_PERSONA),
        // 总结记忆和向量检索到的记忆放在同一块里，先总结、再检索到的
        "MEMORY" to listOf(ContextBlockKind.SUMMARY_MEMORY, ContextBlockKind.VECTOR_MEMORY),
        "B1" to listOf(ContextBlockKind.SUMMARY_MEMORY, ContextBlockKind.VECTOR_MEMORY),
        "WORLD_MIDDLE" to listOf(ContextBlockKind.WORLDBOOK_MIDDLE),
        "B2" to listOf(ContextBlockKind.WORLDBOOK_MIDDLE),
        "STATE" to listOf(ContextBlockKind.CURRENT_STATE),
        "B3" to listOf(ContextBlockKind.CURRENT_STATE),
        "TIME" to listOf(ContextBlockKind.TIME_AND_LAST_TALK),
        "B4" to listOf(ContextBlockKind.TIME_AND_LAST_TALK),
        "DRIVE" to listOf(ContextBlockKind.INNER_DRIVE),
        "B5" to listOf(ContextBlockKind.INNER_DRIVE),
        "LINKS" to listOf(ContextBlockKind.APP_DATA),
        "B6" to listOf(ContextBlockKind.APP_DATA),
        "PLANS" to listOf(ContextBlockKind.PLANS_AND_REMINDERS),
        "B7" to listOf(ContextBlockKind.PLANS_AND_REMINDERS),
        "WORLD_AFTER" to listOf(ContextBlockKind.WORLDBOOK_AFTER),
        "B8" to listOf(ContextBlockKind.WORLDBOOK_AFTER),
    )

    fun kindsOf(code: String): List<ContextBlockKind>? = map[code]
}

// 一个真的拼进提示词的条目
class AssembledItem(
    val itemId: Long,
    val stableCode: String,
    val title: String,
    val content: String,
    val isTask: Boolean,
) {
    // 标题为空（世界书）就原样拼入，不加标题
    val rendered: String get() = if (title.isBlank()) content else "=== $title ===\n$content"
}

// 一个条目为什么没拼进去，给 P3-4 体检和开发者页用
enum class ItemSkipReason {
    DISABLED,
    TASK_NOT_MATCH,
    NO_DATA,
    EMPTY,
    ERROR,
}

class ItemSkip(val itemId: Long, val stableCode: String, val reason: ItemSkipReason)

// 拼装结果。items 是按排序值拼出来的条目，tail 是最近聊天原文加本轮输入（不是预设条目，接在最后）。
// unplaced 是读到了、却没有任何启用条目收的块（比如对应条目被关掉了），不会被偷偷塞进提示词
class OrderedPrompt(
    val items: List<AssembledItem>,
    val skipped: List<ItemSkip>,
    val tail: String,
    val unplaced: List<ContextBlock>,
) {
    val text: String
        get() = (items.map { it.rendered } + listOfNotNull(tail.takeIf { it.isNotEmpty() })).joinToString("\n\n")
}

// 新的拼装器：只按条目的排序值从小到大拼，没有任何固定顺序。
// 输入是这个场景当前使用的预设条目和共用读取结果。旧的按 A、B、C 分组拼装（PromptAssembler）原样保留，留给 P3-6 对账
object OrderedPromptAssembler {

    fun assemble(
        items: List<PresetItemEntity>,
        result: ContextReadResult,
        taskKey: String?,
        context: PromptContext? = null,
        family: ModelFamily? = null,
        stickers: StickerSet = StickerSet.NONE,
        turnInput: String = "",
    ): OrderedPrompt {
        val usable = result.usable
        val sentences = LinkedHashMap<WordVar, String>()
        for (b in usable.filter { it.kind == ContextBlockKind.WORD_COUNT }) {
            WordVar.values().firstOrNull { it.id == b.key }?.let { sentences[it] = b.text }
        }
        // 字数走变量展开，最近原文走最后的 tail，这两种块不算「没人收」
        val consumed = HashSet<ContextBlockKind>()
        consumed.add(ContextBlockKind.WORD_COUNT)
        consumed.add(ContextBlockKind.RECENT_CONTEXT)

        val built = ArrayList<AssembledItem>()
        val skipped = ArrayList<ItemSkip>()
        val sorted = items.sortedWith(compareBy<PresetItemEntity>({ it.sortOrder }, { it.id }))
        for (item in sorted) {
            if (!item.enabled) {
                skipped.add(ItemSkip(item.id, item.stableCode, ItemSkipReason.DISABLED))
                continue
            }
            val limit = taskLimitOf(item)
            if (limit.isNotEmpty() && (taskKey == null || taskKey !in limit)) {
                skipped.add(ItemSkip(item.id, item.stableCode, ItemSkipReason.TASK_NOT_MATCH))
                continue
            }
            // 某一条出了问题只跳过这一条，其余照常拼
            try {
                val one = buildOne(item, usable, sentences, consumed, context, family, stickers)
                if (one.first != null) built.add(one.first!!) else skipped.add(ItemSkip(item.id, item.stableCode, one.second))
            } catch (e: Exception) {
                skipped.add(ItemSkip(item.id, item.stableCode, ItemSkipReason.ERROR))
            }
        }

        val recent = usable.filter { it.kind == ContextBlockKind.RECENT_CONTEXT }.joinToString("\n") { it.text.trim() }
        val tail = listOf(recent, turnInput.trim()).filter { it.isNotEmpty() }.joinToString("\n")
        val unplaced = usable.filter { it.kind !in consumed }
        return OrderedPrompt(built, skipped, tail, unplaced)
    }

    private fun buildOne(
        item: PresetItemEntity,
        usable: List<ContextBlock>,
        sentences: Map<WordVar, String>,
        consumed: MutableSet<ContextBlockKind>,
        context: PromptContext?,
        family: ModelFamily?,
        stickers: StickerSet,
    ): Pair<AssembledItem?, ItemSkipReason> {
        val raw = item.contentSource == PresetItemSource.WORLDBOOK_SLOT
        val reads = raw || item.contentSource == PresetItemSource.DYNAMIC_READ
        var data = ""
        if (reads) {
            val kinds = ReadItemCodes.kindsOf(item.stableCode) ?: return null to ItemSkipReason.NO_DATA
            consumed.addAll(kinds)
            data = kinds
                .map { k -> usable.filter { it.kind == k }.joinToString("\n\n") { it.text.trim() } }
                .filter { it.isNotEmpty() }
                .joinToString("\n\n")
                .trim()
            // 读取类取不到内容，说明和内容整块一起跳过，不留空标题
            if (data.isEmpty()) return null to ItemSkipReason.NO_DATA
        }
        var explain = ""
        var title = ""
        if (!raw) {
            val source = if (isModelTune(item.stableCode)) {
                ModelTuning.pick(item.body, family ?: ModelFamily.GENERIC)
            } else {
                item.body
            }
            explain = expandText(source, sentences, stickers).trim()
            title = item.promptTitle.trim()
        }
        if (context != null) {
            explain = PromptNames.apply(explain, context)
            title = PromptNames.applyTitle(title, context)
            // 群聊里每个成员的资料前面已经标着各自的名字，那里的名字不动
            if (!context.group) data = PromptNames.apply(data, context)
        }
        val body = listOf(explain, data).filter { it.isNotEmpty() }.joinToString("\n\n")
        if (body.isEmpty()) return null to ItemSkipReason.EMPTY
        val isTask = item.itemTag == PresetItemTag.TASK || item.contentSource == PresetItemSource.TASK_TEMPLATE
        return AssembledItem(item.id, item.stableCode, title, body, isTask) to ItemSkipReason.EMPTY
    }

    // 字数变量展开成整句话；没填的整句消失。表情包变量照旧规则展开
    private fun expandText(text: String, sentences: Map<WordVar, String>, stickers: StickerSet): String {
        if (!text.contains("{{")) return text
        var t = text
        for ((v, s) in sentences) {
            val token = "{{" + v.token + "}}"
            if (t.contains(token)) t = t.replace(token, s)
        }
        return PromptVariables.expand(t, emptyMap(), stickers)
    }

    private fun isModelTune(code: String) = code == "MODEL_TUNE" || code == "A9"

    // 限定任务存成文字数组，比如 ["chat","group"]；空数组表示所有任务都用
    private fun taskLimitOf(item: PresetItemEntity): List<String> =
        Regex(""""([^"]*)"""").findAll(item.taskLimit).map { it.groupValues[1] }.toList()
}
