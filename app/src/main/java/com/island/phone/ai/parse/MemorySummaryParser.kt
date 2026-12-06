package com.island.phone.ai.parse

// 记忆总结的解析和校验：模型交出来的 JSON，先宽进地读，再严格校验，通过了才交给写入那一步。
// 对应《07_输出格式总表》第三部分第 6 条。纯文字进、结构出，不碰界面和数据库。
//
// 结果怎么看：
// · Ok，里面有内容：校验通过，可以入库；
// · Ok，里面是空的：模型写了 {"items":[]}，这一次没有值得记的；
// · Failed：不写任何数据。空回复、整段拒绝、认不出结构、中途被截断、校验不过都在这里，
//   原始回复由调用方留着供排查，任务进可重试队列。
object MemorySummaryParser {
    // 梦境总结的 content 必须带这两个词之一
    private val dreamMarks = listOf("梦见", "梦里")

    fun parse(raw: String, kind: MemorySummaryKind, names: NameBook): ParseOutcome<List<MemoryCandidate>> =
        when (val reply = JsonReply.parse(raw)) {
            is ParseOutcome.Failed -> reply
            is ParseOutcome.Ok -> validate(reply.value, reply.rescued, kind, names)
        }

    private fun validate(
        parsed: ParsedJson,
        rescuedBefore: Boolean,
        kind: MemorySummaryKind,
        names: NameBook,
    ): ParseOutcome<List<MemoryCandidate>> {
        // 只写了一半的记忆不能入库
        if (parsed.truncated) {
            return ParseOutcome.Failed(FailReason.TRUNCATED, "回复中途被截断")
        }
        val items = ShapeFix.asItems(parsed.values)
            ?: return ParseOutcome.Failed(FailReason.UNPARSEABLE, "认出了结构，但不是记忆总结")

        val reader = ItemReader(kind, names)
        val out = ArrayList<MemoryCandidate>()
        for ((index, item) in items.withIndex()) {
            val no = index + 1
            val obj = item as? JsonObject
                ?: return ParseOutcome.Failed(FailReason.INVALID, "第${no}项不是对象")
            val candidate = reader.read(obj, no)
                ?: return ParseOutcome.Failed(FailReason.INVALID, reader.problem)
            out.add(candidate)
        }
        return ParseOutcome.Ok(out, rescued = rescuedBefore || reader.fixed)
    }

    private class ItemReader(private val kind: MemorySummaryKind, private val names: NameBook) {
        // 有没有靠容错改过东西（取值写错被换掉、梦境被强制改写等），用来记「靠容错救回」
        var fixed: Boolean = false
            private set

        // read 返回空时，说明为什么校验不过
        var problem: String = ""
            private set

        fun read(obj: JsonObject, no: Int): MemoryCandidate? {
            val content = obj.string("content")?.trim().orEmpty()
            if (content.isEmpty()) {
                problem = "第${no}项没有 content"
                return null
            }
            if (kind == MemorySummaryKind.DREAM && dreamMarks.none { content.contains(it) }) {
                problem = "第${no}项是梦境总结，content 里没有「梦见」或「梦里」"
                return null
            }

            val type = choice(FieldKey.MEMORY_TYPE, obj["memory_type"])
            val importance = whole(FieldKey.MEMORY_IMPORTANCE, obj["importance"])
            val confidence = ValueFallback.fraction(FieldKey.MEMORY_CONFIDENCE, obj["confidence"])
            note(confidence)

            val commitment = commitmentOf(obj, content)
            // 梦境不算约定：约定类型改成普通事件
            val memoryType = if (kind == MemorySummaryKind.DREAM && type == "commitment") {
                fixed = true
                "event"
            } else {
                type
            }

            return MemoryCandidate(
                memoryType = memoryType,
                content = content,
                feeling = obj.string("feeling")?.trim()?.takeIf { it.isNotEmpty() },
                eventTime = eventTimeOf(obj["event_time"]),
                people = names.resolve(obj["people"].toStringList()),
                importance = importance,
                confidence = confidence.value ?: 0.5,
                confidenceGuessed = confidence.defaulted,
                isCommitment = commitment != null,
                commitment = commitment,
                topics = obj["topics"].toStringList(),
                uncertainties = obj["uncertainties"].toStringList(),
            )
        }

        private fun note(c: Coerced<*>) {
            if (c.fixed) fixed = true
        }

        private fun choice(key: String, raw: JsonValue?): String {
            val c = ValueFallback.choice(key, raw)
            note(c)
            return c.value ?: "event"
        }

        private fun whole(key: String, raw: JsonValue?): Int {
            val c = ValueFallback.whole(key, raw)
            note(c)
            return c.value ?: 3
        }

        // 是不是约定，以及约定写了什么。梦境一律不是约定；
        // 是约定但没写内容，就用这条记忆的 content；是约定但没写到期时间，到期时间留空
        private fun commitmentOf(obj: JsonObject, content: String): MemoryCommitment? {
            val box = obj.obj("commitment")
            val flag = ValueFallback.yesNo(FieldKey.MEMORY_COMMITMENT, obj["is_commitment"])
            note(flag)
            val said = flag.value == true

            val described = box?.string("description")?.trim().orEmpty()
                .ifEmpty { (obj.string("commitment") ?: "").trim() }
            val due = box?.string("due_at")?.trim()?.takeIf { it.isNotEmpty() }

            if (kind == MemorySummaryKind.DREAM) {
                if (said || described.isNotEmpty()) fixed = true
                return null
            }
            if (!said) {
                // 没说是约定，却带了约定内容：以 is_commitment 为准，不当约定
                if (described.isNotEmpty() || due != null) fixed = true
                return null
            }
            if (described.isEmpty()) fixed = true
            return MemoryCommitment(described.ifEmpty { content }, due)
        }

        // 事件时间。梦境一律让模型写成全空，由软件按梦发生的时间补，所以模型写了也不认；
        // 精度和依据写错的换成「未知」；开始和结束都没写，精度和依据也是「未知」
        private fun eventTimeOf(raw: JsonValue?): MemoryEventTime {
            if (kind == MemorySummaryKind.DREAM) {
                if (raw != null && raw != JsonNull) fixed = true
                return MemoryEventTime.EMPTY
            }
            return when (raw) {
                is JsonObject -> {
                    val start = raw.string("start")?.trim()?.takeIf { it.isNotEmpty() }
                    val end = raw.string("end")?.trim()?.takeIf { it.isNotEmpty() }
                    if (start == null && end == null) {
                        MemoryEventTime.EMPTY
                    } else {
                        val precision = ValueFallback.choice(FieldKey.MEMORY_PRECISION, raw["precision"])
                        val basis = ValueFallback.choice(FieldKey.MEMORY_BASIS, raw["basis"])
                        note(precision)
                        note(basis)
                        MemoryEventTime(start, end, precision.value ?: "unknown", basis.value ?: "unknown")
                    }
                }
                // 只写了一句日期：当作开始时间，精度和依据不知道
                is JsonString -> {
                    val t = raw.value.trim()
                    if (t.isEmpty()) {
                        MemoryEventTime.EMPTY
                    } else {
                        fixed = true
                        MemoryEventTime(t, null, "unknown", "unknown")
                    }
                }
                else -> MemoryEventTime.EMPTY
            }
        }
    }
}
