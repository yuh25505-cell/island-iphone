package com.island.phone.ai.parse

// 已读不回：TA 看了消息但没有回，同时必须交出一段内心活动（在想什么，或者此刻在做什么）。
// 只有私聊和群聊用，其他场景没有已读不回。写法：{"type":"silent","thought":"内心活动"}，群聊再带 from。
// 纯文字进、结构出，不碰界面和数据库。

// 内部统一形式。thought 一定不是空的
data class SilentRead(override val from: String, val thought: String) : ChatMessage()

internal object ChatSilent {
    // 模型可能写成中文或别的叫法
    private val names = setOf("silent", "已读不回", "看了不回", "已读", "seen", "left_on_read")

    // 只有私聊和群聊有已读不回。主动发消息、查岗、一起听歌里没有，写 [] 也算失败
    fun allowedIn(scene: ChatScene): Boolean = scene == ChatScene.PRIVATE || scene == ChatScene.GROUP

    fun isSilent(item: JsonValue): Boolean {
        val obj = item as? JsonObject ?: return false
        val type = obj.string("type")?.trim()?.lowercase() ?: return false
        return type in names
    }

    // 读不出来（说话人不对、没有内心活动）返回空
    fun read(item: JsonValue, ctx: ChatContext): SilentRead? {
        val obj = item as? JsonObject ?: return null
        val from = speaker(obj.string("from"), ctx) ?: return null
        val raw = obj.string("thought") ?: obj.string("text") ?: obj.string("content") ?: return null
        val thought = TimeMarks.strip(raw).trim()
        return if (thought.isEmpty()) null else SilentRead(from, thought)
    }

    // 私聊：不写或写的是 char 就是 char，别的名字不收；群聊：必须是群里的人
    private fun speaker(raw: String?, ctx: ChatContext): String? {
        val name = raw?.trim()
        if (ctx.isGroup) return ctx.speakerBook.canon(name)
        if (name.isNullOrEmpty() || ctx.speakerBook.has(name)) return ctx.charName
        return null
    }
}
