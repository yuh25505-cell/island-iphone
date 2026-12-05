package com.island.phone.ai.prompt

// 发送快照里「条目顺序」那一列的存法：一串 JSON，每一段一个对象。
// 自己写的小编码器，不依赖安卓的 JSON 类，测试里能直接跑。认不出来的内容读成空，不会出错
object SnapshotCodec {

    fun encode(segments: List<PromptSegment>): String {
        val sb = StringBuilder("[")
        segments.forEachIndexed { index, s ->
            if (index > 0) sb.append(',')
            sb.append("{\"id\":").append(s.itemId)
            sb.append(",\"code\":")
            quote(sb, s.code)
            sb.append(",\"name\":")
            quote(sb, s.name)
            sb.append(",\"task\":").append(s.isTask)
            sb.append(",\"text\":")
            quote(sb, s.text)
            sb.append('}')
        }
        return sb.append(']').toString()
    }

    fun decode(json: String): List<PromptSegment> =
        try {
            Parser(json).parseSegments()
        } catch (e: Exception) {
            emptyList()
        }

    private fun quote(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) {
            when {
                c == '"' -> sb.append("\\\"")
                c == '\\' -> sb.append("\\\\")
                c == '\n' -> sb.append("\\n")
                c == '\r' -> sb.append("\\r")
                c == '\t' -> sb.append("\\t")
                c < ' ' -> sb.append("\\u").append(String.format("%04x", c.code))
                else -> sb.append(c)
            }
        }
        sb.append('"')
    }

    private class Parser(private val s: String) {
        private var i = 0

        private fun ws() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        private fun peek(): Char? {
            ws()
            return if (i < s.length) s[i] else null
        }

        private fun expect(c: Char) {
            ws()
            if (i >= s.length || s[i] != c) throw IllegalArgumentException("expected $c at $i")
            i++
        }

        fun parseSegments(): List<PromptSegment> {
            val out = ArrayList<PromptSegment>()
            expect('[')
            if (peek() == ']') return out
            while (true) {
                out.add(parseObject())
                if (peek() == ',') {
                    i++
                    continue
                }
                expect(']')
                return out
            }
        }

        private fun parseObject(): PromptSegment {
            expect('{')
            var id = 0L
            var code = ""
            var name = ""
            var task = false
            var text = ""
            if (peek() == '}') {
                i++
            } else {
                while (true) {
                    val key = parseString()
                    expect(':')
                    when (key) {
                        "id" -> id = parseNumber()
                        "code" -> code = parseString()
                        "name" -> name = parseString()
                        "task" -> task = parseBool()
                        "text" -> text = parseString()
                        else -> skipValue()
                    }
                    if (peek() == ',') {
                        i++
                        continue
                    }
                    expect('}')
                    break
                }
            }
            return PromptSegment(itemId = id, code = code, name = name, text = text, isTask = task)
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                if (i >= s.length) throw IllegalArgumentException("unterminated string")
                val c = s[i++]
                if (c == '"') return sb.toString()
                if (c != '\\') {
                    sb.append(c)
                    continue
                }
                if (i >= s.length) throw IllegalArgumentException("bad escape")
                val e = s[i++]
                when (e) {
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    '"', '\\', '/' -> sb.append(e)
                    'u' -> {
                        if (i + 4 > s.length) throw IllegalArgumentException("bad unicode escape")
                        sb.append(s.substring(i, i + 4).toInt(16).toChar())
                        i += 4
                    }
                    else -> throw IllegalArgumentException("bad escape")
                }
            }
        }

        private fun parseNumber(): Long {
            ws()
            val start = i
            if (i < s.length && s[i] == '-') i++
            while (i < s.length && s[i].isDigit()) i++
            if (start == i) throw IllegalArgumentException("expected number")
            return s.substring(start, i).toLong()
        }

        private fun parseBool(): Boolean {
            ws()
            if (s.startsWith("true", i)) {
                i += 4
                return true
            }
            if (s.startsWith("false", i)) {
                i += 5
                return false
            }
            throw IllegalArgumentException("expected boolean")
        }

        private fun skipValue() {
            when (peek()) {
                '"' -> parseString()
                't', 'f' -> parseBool()
                else -> parseNumber()
            }
        }
    }
}
