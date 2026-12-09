package com.island.phone.ai.memory.merge

// 记忆表里「人物、主题」这类字段存的是一串文字的 JSON 数组（如 ["char:1","unknown:路人"]）。
// 这里自己写读写，不用安卓自带的 JSON 工具，这样电脑上的测试也能直接跑。
object MemoryListCodec {

    fun encode(items: List<String>): String = buildString {
        append('[')
        items.forEachIndexed { index, item ->
            if (index > 0) append(',')
            append('"')
            item.forEach { ch ->
                when {
                    ch == '"' -> append("\\\"")
                    ch == '\\' -> append("\\\\")
                    ch == '\n' -> append("\\n")
                    ch == '\r' -> append("\\r")
                    ch == '\t' -> append("\\t")
                    ch < ' ' -> append("\\u%04x".format(ch.code))
                    else -> append(ch)
                }
            }
            append('"')
        }
        append(']')
    }

    // 读不出来、格式不对的都当空列表，不报错
    fun decode(text: String?): List<String> {
        if (text == null) return emptyList()
        val s = text.trim()
        if (s.length < 2 || s[0] != '[') return emptyList()
        val out = ArrayList<String>()
        var i = 1
        while (i < s.length) {
            val c = s[i]
            if (c == ']') return out
            if (c != '"') {
                i++
                continue
            }
            val sb = StringBuilder()
            i++
            while (i < s.length && s[i] != '"') {
                val ch = s[i]
                if (ch == '\\' && i + 1 < s.length) {
                    i++
                    when (val e = s[i]) {
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000c')
                        'u' -> {
                            val code = if (i + 4 < s.length) s.substring(i + 1, i + 5).toIntOrNull(16) else null
                            if (code != null) {
                                sb.append(code.toChar())
                                i += 4
                            } else {
                                sb.append('u')
                            }
                        }
                        else -> sb.append(e)
                    }
                } else {
                    sb.append(ch)
                }
                i++
            }
            out.add(sb.toString())
            i++
        }
        return out
    }
}
