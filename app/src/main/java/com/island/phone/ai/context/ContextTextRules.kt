package com.island.phone.ai.context

// 所有块读完后统一做的文字处理：把 {{char}}、{{user}} 换成真实名字。
// 时间标记在读聊天原文时已经按「只清角色自己写的话」处理，内在驱动换档位在内在驱动模块里做，这里不再重复
object ContextTextRules {
    private val CHAR = Regex("""\{\{\s*char\s*\}\}""", RegexOption.IGNORE_CASE)
    private val USER = Regex("""\{\{\s*user\s*\}\}""", RegexOption.IGNORE_CASE)

    // 名字是空的就原样不动，不会把变量换成空
    fun replaceNames(text: String, charName: String?, userName: String?): String {
        if (!text.contains("{{")) return text
        var out = text
        if (!charName.isNullOrBlank()) out = out.replace(CHAR, Regex.escapeReplacement(charName))
        if (!userName.isNullOrBlank()) out = out.replace(USER, Regex.escapeReplacement(userName))
        return out
    }
}
