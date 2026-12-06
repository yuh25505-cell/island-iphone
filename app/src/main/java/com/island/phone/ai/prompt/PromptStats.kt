package com.island.phone.ai.prompt

// 预设页面上的字数统计和体检提示
object PromptStats {

    // 每个条目的「撤销」最多留几个旧版本
    const val HISTORY_MAX = 5

    // 相遇的四种文风，四选一，开了不止一种时体检提醒
    private val ENCOUNTER_STYLES = setOf(
        PromptSlot.ENC_STYLE_A,
        PromptSlot.ENC_STYLE_B,
        PromptSlot.ENC_STYLE_C,
        PromptSlot.ENC_STYLE_D,
    )

    // 世界书里通常也会写的几条：用户加载了世界书，这几条最容易和世界书重复
    private val WORLD_BOOK_OVERLAP = listOf(
        PromptSlot.REALNESS,
        PromptSlot.CHAT_HABIT,
        PromptSlot.STYLE,
        PromptSlot.BANNED,
    )

    // 双花括号里的内容
    private val TOKEN = Regex("""\{\{([^{}\n]*)\}\}""")

    // 一条条目自己写的文字有多少字（字数变量按各 App 里填的展开后算，没填按空算）
    // 模型微调里有好几段、每次只发一段，按最长的那一段算
    fun moduleChars(module: PromptModule, limits: Map<String, WordLimit>): Int {
        if (!module.hasText) return 0
        val expanded = PromptVariables.expand(module.text, limits)
        if (module.slot == PromptSlot.MODEL_TUNE) return ModelTuning.longestChars(expanded)
        return expanded.trim().length
    }

    // 所有开着的条目加起来
    fun totalChars(preset: PromptPreset, limits: Map<String, WordLimit>): Int =
        preset.modules.filter { it.enabled }.sumOf { moduleChars(it, limits) }

    // 某一组里开着的条目加起来
    fun groupChars(preset: PromptPreset, group: PromptGroup, limits: Map<String, WordLimit>): Int =
        preset.groupModules(group).filter { it.enabled }.sumOf { moduleChars(it, limits) }

    // 这套预设用在哪：看开着的条目里有哪些 App 的任务指令，没有就是通用
    fun purpose(preset: PromptPreset): String {
        val labels = LinkedHashSet<String>()
        for (m in preset.modules) {
            if (!m.enabled) continue
            val key = m.task ?: continue
            labels.add(
                when (key) {
                    "chat", "group", "chat_active" -> "线上聊天"
                    "encounter", "encounter_summary" -> "线下相遇"
                    "dream", "dream_if", "dream_theater", "dream_summary" -> "栖迟"
                    else -> PromptTask.fromKey(key)?.label ?: key
                },
            )
        }
        return if (labels.isEmpty()) "通用" else labels.joinToString("、")
    }

    // 体检：只提醒，不拦。说的都是用大白话能看懂的话
    // worldBookLoaded：用户有没有加载世界书。加载了，就提醒容易和世界书重复的几条（世界书功能做好后由它传进来）
    // 「输出格式有没有放在最后」这一项，新的体检（ai/prompt/check）已经管了，这里不再重复
    fun check(
        preset: PromptPreset,
        task: PromptTask?,
        limits: Map<String, WordLimit>,
        worldBookLoaded: Boolean = false,
    ): List<String> {
        val hints = ArrayList<String>()
        val active = preset.modules.filter { m ->
            m.enabled && (m.task == null || (task != null && m.task == task.key))
        }
        for (m in active) {
            if (m.hasText && !m.reads && m.text.isBlank()) hints.add("「${m.name}」开着，但是没有内容")
        }
        val seen = HashMap<String, PromptModule>()
        for (m in active) {
            if (!m.hasText || m.text.isBlank()) continue
            val key = m.text.trim()
            val first = seen[key]
            if (first == null) {
                seen[key] = m
            } else {
                hints.add("「${first.name}」和「${m.name}」写的内容一模一样")
            }
        }
        // 用户自己改过的条目里，写错的变量不会被换掉，会原样发给模型。内置的原文不查
        for (m in active) {
            if (!m.hasText || m.text.isBlank()) continue
            if (m.slot != null && m.text == m.slot.defaultText) continue
            val bad = TOKEN.findAll(m.text)
                .map { it.groupValues[1].trim() }
                .firstOrNull { !PromptVariables.isKnownToken(it) }
            if (bad != null) hints.add("「${m.name}」里有软件认不出的变量「{{$bad}}」，会原样发给模型，检查一下有没有写错")
        }
        if (active.count { it.slot in ENCOUNTER_STYLES } > 1) {
            hints.add("相遇的文风开了不止一种，模型可能写乱，建议只留一种")
        }
        if (worldBookLoaded) {
            for (slot in WORLD_BOOK_OVERLAP) {
                val m = active.firstOrNull { it.slot == slot } ?: continue
                hints.add("「${m.name}」开着，你的世界书如果已经写了同样的内容，可以关掉这一条")
            }
        }
        return hints
    }
}
