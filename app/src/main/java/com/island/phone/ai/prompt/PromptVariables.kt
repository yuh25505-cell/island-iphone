package com.island.phone.ai.prompt

// 用户在某个 App 设置里填的「最少」「最多」字数，都不填就是空
data class WordLimit(val min: Int? = null, val max: Int? = null)

// 一张表情包：name 是名字，description 是识图识别出来的画面（没开识图或没识别到就是空）
data class StickerInfo(val name: String, val description: String = "")

// 这一次可以发的表情包清单。vision 是识图开没开：开了，清单和格式里就带上画面内容
data class StickerSet(val items: List<StickerInfo> = emptyList(), val vision: Boolean = false) {
    companion object {
        val NONE = StickerSet()
    }
}

// 提示词正文里的变量。字数不放在预设里，由各 App 自己的设置保存，拼装时按变量去取。
// id 是保存时用的名字，token 是写在提示词里的 {{变量名}}，subject 是展开成整句话时的开头
enum class WordVar(val id: String, val token: String, val subject: String, val app: String) {
    ENCOUNTER("encounter", "相遇字数", "字数", "相遇"),
    ENCOUNTER_SUMMARY("encounter_summary", "相遇总结字数", "总结字数", "相遇"),
    DREAM_ROUND("dream_round", "栖迟每轮字数", "每一轮正文的字数", "栖迟"),
    DREAM_WAKE("dream_wake", "栖迟醒来字数", "醒来那一段的字数", "栖迟"),
    THEATER("theater", "小剧场字数", "字数", "栖迟"),
    NOVEL_CHAPTER("novel_chapter", "文学城每章字数", "每一章的字数", "文学城"),
    DIARY("diary", "日记字数", "字数", "情侣空间"),
}

object PromptVariables {
    private const val T_LIST = "{{表情包清单}}"
    private const val T_FORMAT = "{{表情包格式}}"
    private const val T_EXAMPLE = "{{表情包例子}}"

    // 两个都填：字数在 X 到 Y 字之间。只填一个：不少于 / 不超过。都不填：空
    fun sentence(variable: WordVar, limit: WordLimit?): String {
        val a = limit?.min?.takeIf { it > 0 }
        val b = limit?.max?.takeIf { it > 0 }
        return when {
            a != null && b != null -> "${variable.subject}在${minOf(a, b)}到${maxOf(a, b)}字之间。"
            a != null -> "${variable.subject}不少于${a}字。"
            b != null -> "${variable.subject}不超过${b}字。"
            else -> ""
        }
    }

    // 双花括号里的名字，软件认不认识：名字替换（char、user）、字数变量、表情包变量。
    // 预设体检用它找出用户写错的变量，写错的变量拼装时会原样发给模型
    fun isKnownToken(name: String): Boolean {
        val n = name.trim()
        if (n.equals("char", ignoreCase = true) || n.equals("user", ignoreCase = true)) return true
        if (WordVar.values().any { it.token == n }) return true
        val full = "{{" + n + "}}"
        return full == T_LIST || full == T_FORMAT || full == T_EXAMPLE
    }

    // 把正文里的变量换成整句话。字数变量展开成空时，只剩变量的那一行整行去掉，整句消失。
    // 表情包变量（清单、格式、例子）：没有可用的表情包时，清单和格式所在的整行一起消失，例子在数组里那一项消失
    fun expand(text: String, limits: Map<String, WordLimit>, stickers: StickerSet = StickerSet.NONE): String {
        if (!text.contains("{{")) return text
        val out = ArrayList<String>()
        for (line in text.split("\n")) {
            var current = stickerLine(line, stickers) ?: continue
            var touched = false
            for (v in WordVar.values()) {
                val token = "{{" + v.token + "}}"
                if (current.contains(token)) {
                    current = current.replace(token, sentence(v, limits[v.id]))
                    touched = true
                }
            }
            if (touched && current.isBlank()) continue
            out.add(current)
        }
        return out.joinToString("\n")
    }

    // 名字和画面内容里不允许有「｜」、英文双引号、反斜杠和换行
    private fun clean(s: String): String =
        s.replace("｜", " ").replace("\"", "").replace("\\", "").replace("\r", " ").replace("\n", " ").trim()

    private fun usable(set: StickerSet): List<StickerInfo> =
        set.items.map { StickerInfo(clean(it.name), clean(it.description)) }.filter { it.name.isNotEmpty() }

    private fun listText(items: List<StickerInfo>, vision: Boolean): String {
        val lines = items.map { if (vision && it.description.isNotEmpty()) it.name + "｜" + it.description else it.name }
        return "\n" + lines.joinToString("\n")
    }

    private fun formatText(vision: Boolean): String =
        if (vision) {
            """{"type":"emoji","name":"表情包名字","description":"清单里这个名字后面的画面内容，照抄"}"""
        } else {
            """{"type":"emoji","name":"表情包名字"}"""
        }

    private fun exampleText(item: StickerInfo, vision: Boolean): String =
        if (vision && item.description.isNotEmpty()) {
            """{"type":"emoji","name":"${item.name}","description":"${item.description}"}"""
        } else {
            """{"type":"emoji","name":"${item.name}"}"""
        }

    // 返回 null 表示这一整行要去掉
    private fun stickerLine(line: String, set: StickerSet): String? {
        if (!line.contains(T_LIST) && !line.contains(T_FORMAT) && !line.contains(T_EXAMPLE)) return line
        val items = usable(set)
        val has = items.isNotEmpty()
        var cur = line
        if (cur.contains(T_LIST) || cur.contains(T_FORMAT)) {
            if (!has) return null
            cur = cur.replace(T_LIST, listText(items, set.vision))
            cur = cur.replace(T_FORMAT, formatText(set.vision))
        }
        if (cur.contains(T_EXAMPLE)) {
            if (has) {
                cur = cur.replace(T_EXAMPLE, exampleText(items.random(), set.vision))
            } else {
                val token = Regex.escape(T_EXAMPLE)
                cur = cur.replace(Regex("\\s*,\\s*$token"), "")
                cur = cur.replace(Regex("$token\\s*,\\s*"), "")
                cur = cur.replace(T_EXAMPLE, "")
                if (cur.isBlank()) return null
            }
        }
        return cur
    }
}
