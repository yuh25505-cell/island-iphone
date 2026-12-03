package com.island.phone.ai.parse

// 聊天数组的统一入口：先清理、宽进地读，再逐项变成内部统一形式并核对。
// 对应《消息输出格式》第十部分和《07_输出格式总表》第三部分。纯文字进、结构出，不碰界面和数据库。
//
// 结果怎么看：
// · Ok，里面有消息：照常显示；
// · Ok，里面只有一个 SilentRead：私聊或群聊里 TA 已读不回，带着内心活动；
// · Failed：这一次请求失败（空回复、整段拒绝、整段解析失败、每一项都被丢掉），交给降级和重试。
//   空回复不当作「看了不回」。
//   私聊和群聊里写了 []、或者写了没有内心活动的已读不回，原因是 NO_THOUGHT：TA 已读不回就必须有内心活动，
//   不能调用了模型却什么都没返回。
//   其余场景（主动发消息、查岗被发现之后、音乐一起听）没有已读不回，写 [] 同样算失败（EMPTY），必须有内容。
object ChatArrayParser {

    fun parse(raw: String, ctx: ChatContext): ParseOutcome<List<ChatMessage>> {
        val reader = ChatItemReader(ctx)
        return when (val json = JsonReply.parse(raw)) {
            is ParseOutcome.Failed -> whenFailed(json, raw, reader)
            is ParseOutcome.Ok -> fromJson(json.value, json.rescued, reader, ctx)
        }
    }

    private fun whenFailed(
        json: ParseOutcome.Failed,
        raw: String,
        reader: ChatItemReader,
    ): ParseOutcome<List<ChatMessage>> {
        // 空回复、整段拒绝：这一次请求失败
        if (json.reason != FailReason.UNPARSEABLE) return json
        // 完全认不出是数组：整段当一条文字消息（群聊认不出是谁说的，不收）
        val whole = reader.readWholeText(ReplyCleaner.clean(raw))
            ?: return ParseOutcome.Failed(FailReason.UNPARSEABLE, "认不出是数组，也没法当一条文字")
        return ParseOutcome.Ok(listOf(whole), rescued = true)
    }

    private fun fromJson(
        parsed: ParsedJson,
        rescued: Boolean,
        reader: ChatItemReader,
        ctx: ChatContext,
    ): ParseOutcome<List<ChatMessage>> {
        val items = ShapeFix.asItems(parsed.values, listOf("messages", "list"))
            ?: return ParseOutcome.Failed(FailReason.UNPARSEABLE, "认出了结构，但不是消息")
        val needThought = ChatSilent.allowedIn(ctx.scene)

        if (items.isEmpty()) {
            // 私聊、群聊里已读不回必须带内心活动，光写 [] 不行
            if (needThought) return ParseOutcome.Failed(FailReason.NO_THOUGHT, "写了 []，没有内心活动")
            // 其余场景没有已读不回，[] 也不行
            return ParseOutcome.Failed(FailReason.EMPTY, "写了 []，这个场景必须有内容")
        }

        val out = ArrayList<ChatMessage>()
        val silents = ArrayList<SilentRead>()
        var sawSilent = false
        var dropped = 0
        for (item in items) {
            if (needThought && ChatSilent.isSilent(item)) {
                sawSilent = true
                val s = ChatSilent.read(item, ctx)
                if (s == null) dropped++ else silents.add(s)
                continue
            }
            val m = reader.read(item)
            if (m == null) dropped++ else out.add(m)
        }

        // 既回了消息又写了已读不回：以回了消息为准，已读不回丢掉
        if (out.isNotEmpty()) {
            val extra = silents.size
            return ParseOutcome.Ok(
                out,
                rescued = rescued || reader.fixed || extra > 0,
                dropped = dropped + extra,
            )
        }
        // 只有已读不回：留一个，多写的丢掉
        if (silents.isNotEmpty()) {
            return ParseOutcome.Ok(
                listOf(silents[0]),
                rescued = rescued || silents.size > 1,
                dropped = dropped + silents.size - 1,
            )
        }
        // 写了已读不回，但没有内心活动（或说话人不对）
        if (sawSilent) return ParseOutcome.Failed(FailReason.NO_THOUGHT, "已读不回没有内心活动")
        // 写了东西，但每一项都被丢掉（比如全是替{{user}}发的）：不是「看了不回」，当失败
        return ParseOutcome.Failed(FailReason.INVALID, "每一项都被丢掉了")
    }
}
