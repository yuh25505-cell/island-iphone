package com.island.phone.ai.parse

// 把模型交出来的一项变成内部统一形式，并做认人、认东西的核对。
// 对应《消息输出格式》第十部分第 7 到 17 条、第 21 条。返回空表示这一项丢掉。
// 原则：任何时候都不能因为模型写错，就把消息显示成别人发的。
internal class ChatItemReader(private val ctx: ChatContext) {

    // 有没有靠容错改过东西（去掉多余前缀、降级成文字等），用来记「靠容错救回」
    var fixed: Boolean = false
        private set

    fun read(item: JsonValue): ChatMessage? = when (item) {
        is JsonString -> {
            val speaker = defaultSpeaker()
            if (speaker == null) null else textMessage(speaker, item.value)
        }
        is JsonObject -> readObject(item)
        else -> null
    }

    // 认不出是数组时，整段当一条文字消息
    fun readWholeText(raw: String): ChatMessage? {
        val speaker = defaultSpeaker() ?: return null
        return textMessage(speaker, raw)
    }

    // 私聊类场景：文字不带 from 就是 char；群聊里没写 from 认不出是谁说的，不收
    private fun defaultSpeaker(): String? = if (ctx.isGroup) null else ctx.charName

    private fun readObject(item: JsonObject): ChatMessage? {
        val from = resolveFrom(item.string("from")) ?: return null
        val rawType = item.string("type")
        val type = ChatTypeTable.canonical(rawType)
        if (type == null) {
            // 不认识的 type：带 text 或 description 的当文字，都没有就跳过
            if (!rawType.isNullOrBlank()) fixed = true
            return fallbackText(from, item)
        }
        if (!ChatTypeTable.allows(ctx.scene, type)) {
            // 这个场景不允许的类型：同样降级
            fixed = true
            return fallbackText(from, item)
        }
        return when (type) {
            "text" -> textMessage(from, item.string("text") ?: item.string("content"))
            "image" -> image(from, item)
            "emoji" -> emoji(from, item)
            "voice" -> voice(from, item)
            "transfer" -> transfer(from, item)
            "transfer_reply" -> transferReply(from, item)
            "recall" -> ChatMessage.Recall(from)
            "quote" -> quote(from, item)
            "location" -> location(from, item)
            "call" -> call(from, item)
            "pat" -> pat(from, item)
            "music" -> music(from, item)
            "delivery" -> delivery(from, item)
            else -> fallbackText(from, item)
        }
    }

    // 谁发的。私聊类：不写或写的是 char 就是 char（写了的去掉），写成{{user}}或别的名字整项丢掉（模型替别人发言了）；
    // 群聊：必须是群里的人，{{user}}的发言不由模型写
    private fun resolveFrom(raw: String?): String? {
        val name = raw?.trim()
        if (ctx.isGroup) return ctx.speakerBook.canon(name)
        if (name.isNullOrEmpty()) return ctx.charName
        if (ctx.speakerBook.has(name)) {
            fixed = true
            return ctx.charName
        }
        return null
    }

    private fun fallbackText(from: String, item: JsonObject): ChatMessage? =
        textMessage(from, item.string("text") ?: item.string("description"))

    private fun textMessage(from: String, raw: String?): ChatMessage? {
        if (raw == null) return null
        val t = tidy(raw, from)
        if (t.isEmpty()) return null
        if (t != raw.trim()) fixed = true
        return ChatMessage.Text(from, t)
    }

    // 去掉模型自己写的时间标记和「名字：」前缀（名字是说话人自己的才去）
    private fun tidy(text: String, from: String): String {
        var t = TimeMarks.strip(text).trim()
        for (sep in listOf("：", ":")) {
            val prefix = from + sep
            if (t.startsWith(prefix)) {
                t = t.substring(prefix.length).trim()
                break
            }
        }
        return t
    }

    private fun image(from: String, item: JsonObject): ChatMessage? {
        val d = (item.string("description") ?: item.string("text"))?.trim().orEmpty()
        return if (d.isEmpty()) null else ChatMessage.Image(from, d)
    }

    // 表情包：按 name 在表情包库里找；找不到用 description 比对；还找不到，
    // name 或 text 只由 emoji 符号组成就当文字发；其他情况丢掉，不乱配别的表情包
    private fun emoji(from: String, item: JsonObject): ChatMessage? {
        val name = item.string("name")?.trim().orEmpty()
        val desc = item.string("description")?.trim().orEmpty()
        val sticker = findSticker(name, desc)
        if (sticker != null) {
            if (sticker.name != name) fixed = true
            return ChatMessage.Emoji(from, sticker.name, sticker.description)
        }
        fixed = true
        val symbols = listOf(name, item.string("text")?.trim().orEmpty()).firstOrNull { isEmojiText(it) }
        return if (symbols != null) ChatMessage.Text(from, symbols) else null
    }

    private fun findSticker(name: String, desc: String): StickerInfo? {
        if (name.isNotEmpty()) {
            ctx.stickers.firstOrNull { it.name == name }?.let { return it }
        }
        val key = squash(desc)
        if (key.isNotEmpty()) {
            ctx.stickers.firstOrNull { squash(it.description.orEmpty()) == key }?.let { return it }
        }
        return null
    }

    private fun voice(from: String, item: JsonObject): ChatMessage? {
        val t = (item.string("text") ?: item.string("content"))?.trim().orEmpty()
        if (t.isEmpty()) return null
        val seconds = item.number("seconds")?.toInt()?.takeIf { it in 1..600 }
        return ChatMessage.Voice(from, t, seconds)
    }

    private fun transfer(from: String, item: JsonObject): ChatMessage? {
        val amount = item.number("amount") ?: return null
        if (amount.isNaN() || amount.isInfinite() || amount <= 0.0) return null
        return ChatMessage.Transfer(from, amount, item.string("note")?.trim().orEmpty())
    }

    // 取值不在表里：跳过这一项
    private fun transferReply(from: String, item: JsonObject): ChatMessage? {
        val accept = when (item.string("action")?.trim()?.lowercase().orEmpty()) {
            "accept", "收下", "接收", "收款" -> true
            "return", "退回", "退还" -> false
            else -> return null
        }
        return ChatMessage.TransferReply(from, accept)
    }

    // 引用：先在聊天记录里找这句话；找不到就不显示引用，只把 text 当一条普通文字发出去
    private fun quote(from: String, item: JsonObject): ChatMessage? {
        val text = item.string("text")?.trim().orEmpty()
        val quote = item.string("quote")?.trim().orEmpty()
        val author = item.string("quote_from")?.trim().orEmpty()
        val line = findQuoted(author, quote)
        if (line == null) {
            fixed = true
            return textMessage(from, text)
        }
        val t = tidy(text, from)
        if (t.isEmpty()) return null
        return ChatMessage.Quote(from, line.from, line.text, t)
    }

    // 先原样比，再去掉空格和标点比。没写作者就在双方的记录里找，同一句话两边都有取最近的一条
    private fun findQuoted(author: String, quote: String): HistoryLine? {
        if (quote.isEmpty()) return null
        var pool = ctx.history
        if (author.isNotEmpty()) {
            val canon = ctx.everyoneBook.canon(author) ?: return null
            pool = pool.filter { it.from == canon }
        }
        pool.lastOrNull { it.text == quote }?.let { return it }
        val key = squash(quote)
        if (key.isEmpty()) return null
        return pool.lastOrNull { squash(it.text) == key }
    }

    private fun location(from: String, item: JsonObject): ChatMessage? {
        val address = item.string("address")?.trim().orEmpty()
        val name = item.string("name")?.trim().orEmpty().ifEmpty { address }
        return if (name.isEmpty()) null else ChatMessage.Location(from, name, address)
    }

    // 取值不在表里（包括没写）：跳过这一项
    private fun call(from: String, item: JsonObject): ChatMessage? {
        val video = when (item.string("mode")?.trim()?.lowercase().orEmpty()) {
            "voice", "语音", "audio" -> false
            "video", "视频" -> true
            else -> return null
        }
        return ChatMessage.Call(from, video)
    }

    // 拍一拍：私聊里没写 target 补成{{user}}；群聊里没写就丢。
    // 名字不是真有的人，不显示。from 在 resolveFrom 里已经核对过（写成{{user}}的已经丢了）
    private fun pat(from: String, item: JsonObject): ChatMessage? {
        val rawTarget = item.string("target")?.trim()
        val target = if (rawTarget.isNullOrEmpty()) {
            if (ctx.isGroup) return null
            fixed = true
            ctx.userName
        } else {
            ctx.everyoneBook.canon(rawTarget) ?: return null
        }
        return ChatMessage.Pat(from, target)
    }

    // 分享歌曲：只认歌名和歌手。模型就算写了 note（附言）也不收，歌曲卡片不带附言
    private fun music(from: String, item: JsonObject): ChatMessage? {
        val title = item.string("title")?.trim().orEmpty()
        if (title.isEmpty()) return null
        return ChatMessage.Music(
            from,
            title,
            item.string("artist")?.trim().orEmpty(),
            "",
        )
    }

    private fun delivery(from: String, item: JsonObject): ChatMessage? {
        val shop = item.string("shop")?.trim().orEmpty()
        if (shop.isEmpty()) return null
        return ChatMessage.Delivery(
            from,
            shop,
            item["items"].toStringList(),
            item.string("note")?.trim().orEmpty(),
        )
    }

    // 去掉空格和标点再比
    private fun squash(s: String): String = s.filter { it.isLetterOrDigit() }.lowercase()

    // 只由 emoji 符号组成（可夹空格、连接符）
    private fun isEmojiText(s: String): Boolean {
        val t = s.trim()
        if (t.isEmpty()) return false
        var i = 0
        var any = false
        while (i < t.length) {
            val cp = t.codePointAt(i)
            i += Character.charCount(cp)
            if (cp == 0x200D || cp == 0xFE0F || cp == 0x20E3 || Character.isWhitespace(cp)) continue
            val ok = cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2300..0x23FF ||
                cp in 0x2B00..0x2BFF || cp in 0x2190..0x21FF || cp == 0x00A9 || cp == 0x00AE ||
                cp == 0x203C || cp == 0x2049 || cp == 0x3030 || cp == 0x303D || cp == 0x3297 || cp == 0x3299
            if (!ok) return false
            any = true
        }
        return any
    }
}
