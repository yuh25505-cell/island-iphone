package com.island.phone.ai.context.modules

import com.island.phone.ai.context.ContextBlock
import com.island.phone.ai.context.ContextBlockKind
import com.island.phone.ai.context.ContextReadRequest
import com.island.phone.ai.context.ContextScenes
import com.island.phone.ai.context.SkipReason
import com.island.phone.ai.prompt.PromptReplyCleaner
import com.island.phone.data.db.MessageEntity
import com.island.phone.data.db.MessageKind
import com.island.phone.data.db.SenderType
import com.island.phone.data.repo.LocationContent
import com.island.phone.data.repo.MusicContent
import com.island.phone.data.repo.PatContent
import com.island.phone.data.repo.TransferContent

// 最近聊天原文。每一条都带说话人（from），私聊也一样，模型只看 from 认人。
// 现在聊天表里有文字、引用、图片、表情包、语音、转账、位置、拍一拍、分享歌曲、撤回、已读不回；通话、点外卖等做好后在 ChatLineWriter 里补。
// 相遇、栖迟的历史、群聊的记录等各自接入时再接，现在返回写明原因的跳过块。
// 记忆总结指定「一段消息编号范围」的读取已经接上（0.1.217）
class RecentChatModule(private val defaultCount: Int = DEFAULT_COUNT) : ContextModule {
    override val kind = ContextBlockKind.RECENT_CONTEXT

    override suspend fun read(request: ContextReadRequest, env: ContextEnv): List<ContextBlock> {
        val source = "messages"
        when (ContextScenes.historySource(request.sceneId, request.taskType)) {
            ContextScenes.HistorySource.MEET -> return listOf(skip("相遇记录接入后读取", source, env.now))
            ContextScenes.HistorySource.DREAM -> return listOf(skip("梦境记录接入后读取", source, env.now))
            ContextScenes.HistorySource.CHAT -> Unit
        }
        if (request.groupId != null) return listOf(skip("群聊记录群聊做好后接上", source, env.now))
        val charId = request.characterId ?: return listOf(skip("没有指定角色", source, env.now))
        val range = request.sourceRange
        val pointsToRange = range != null && range.recentCount == null &&
            (range.startTime != null || range.endTime != null || range.startRecordId != null || range.endRecordId != null)
        val charName = env.data.character(charId)?.name ?: return listOf(skip("找不到这个角色", source, env.now, charId))
        val userName = env.data.persona(request.userPersonaId)?.name ?: return listOf(skip("没有可用的人设", source, env.now, charId))

        if (range != null && pointsToRange) {
            val from = range.startRecordId
            val to = range.endRecordId
            if (from == null || to == null) {
                return listOf(
                    ContextBlock.skipped(kind, SkipReason.FAILED, "指定一段范围要同时给出起止消息编号", source, env.now, ownerCharacterId = charId),
                )
            }
            val inRange = linesOf(env.data.messagesInRange(charId, from, to), charName, userName, env)
            return listOf(
                ContextBlock.of(kind, inRange.joinToString("\n"), source, env.now, ownerCharacterId = charId),
            )
        }

        val count = (range?.recentCount ?: defaultCount).coerceIn(1, MAX_COUNT)
        val lines = linesOf(env.data.recentMessages(charId, count), charName, userName, env)
        return listOf(
            ContextBlock.of(kind, lines.joinToString("\n"), source, env.now, ownerCharacterId = charId),
        )
    }

    // 每条消息写成一行。引用的那句话在这批消息里找，找不到（已经超出读取范围）就只写回复的文字
    private suspend fun linesOf(list: List<MessageEntity>, charName: String, userName: String, env: ContextEnv): List<String> {
        val byId = list.associateBy { it.id }
        return list.mapNotNull { m ->
            ChatLineWriter.line(m, charName, userName, stickerNote(m, env), byId[m.quotedId])
        }
    }

    private suspend fun stickerNote(m: MessageEntity, env: ContextEnv): String =
        if (m.kind == MessageKind.STICKER) env.data.stickerDescription(m.filePath, m.content) else ""

    private fun skip(detail: String, source: String, now: Long, owner: Long? = null) =
        ContextBlock.skipped(kind, SkipReason.EMPTY, detail, source, now, ownerCharacterId = owner)

    companion object {
        // 起步默认值，真机实测后再调
        const val DEFAULT_COUNT = 30
        const val MAX_COUNT = 500
    }
}

// 把一条消息写成发给模型的一行。依据《消息输出格式》第八部分
object ChatLineWriter {
    // 我发的图片，content 里记的是「宽x高」，识图之后是「宽x高x画面描述」；只把画面描述发给模型
    private val sizeText = Regex("\\d+x\\d+(?:x(.*))?", RegexOption.DOT_MATCHES_ALL)

    // 这几个字段在记录里写成数字，不加引号
    private val numberFields = setOf("amount")

    // quoted：这条消息引用的那条（没引用或找不到时是空）。一条消息有时写成两行（角色自己撤回的：原文加一行撤回）
    fun line(m: MessageEntity, charName: String, userName: String, stickerNote: String = "", quoted: MessageEntity? = null): String? {
        val from = when (m.senderType) {
            SenderType.USER -> userName
            SenderType.CHAR -> charName
            else -> return null
        }
        // 角色自己写的话里夹着的时间标记要去掉
        val text = if (m.senderType == SenderType.CHAR) PromptReplyCleaner.stripTimeMarks(m.content) else m.content
        // 撤回：角色自己撤回的，原文留着再跟一行撤回（角色记得自己写过什么）；我撤回的，只留一行撤回（角色不知道内容）
        if (m.kind == MessageKind.RECALLED) {
            val recall = json(listOf("from" to from, "type" to "recall"))
            if (m.senderType == SenderType.USER || text.isBlank()) return recall
            return json(listOf("from" to from, "text" to text)) + "\n" + recall
        }
        // 拍一拍：谁拍了谁，用存下来的两个名字
        if (m.kind == MessageKind.PAT) {
            val pat = PatContent.parse(m.content) ?: return null
            return json(listOf("from" to pat.from, "type" to "pat", "target" to pat.target))
        }
        val fields = ArrayList<Pair<String, String>>()
        fields.add("from" to from)
        when (m.kind) {
            MessageKind.TEXT -> {
                if (text.isBlank()) return null
                // 引用：写清「引用的是谁的话」和原文；只引用文字消息
                if (quoted != null && quoted.kind == MessageKind.TEXT && quoted.content.isNotBlank()) {
                    val author = if (quoted.senderType == SenderType.USER) userName else charName
                    fields.add("type" to "quote")
                    fields.add("quote_from" to author)
                    fields.add("quote" to quoted.content)
                }
                fields.add("text" to text)
            }
            MessageKind.IMAGE -> {
                fields.add("type" to "image")
                val size = sizeText.matchEntire(m.content)
                val description = if (size == null) m.content else size.groupValues[1]
                if (description.isNotBlank()) fields.add("description" to description)
            }
            MessageKind.STICKER -> {
                if (m.content.isBlank()) return null
                fields.add("type" to "emoji")
                fields.add("name" to m.content)
                if (stickerNote.isNotBlank()) fields.add("description" to stickerNote)
            }
            MessageKind.VOICE -> {
                fields.add("type" to "voice")
                if (text.isNotBlank()) fields.add("text" to text)
            }
            MessageKind.TRANSFER -> {
                // 转账：金额（元）、备注、处理到哪一步了（pending 还没处理、accepted 已收下、returned 已退回）
                fields.add("type" to "transfer")
                val transfer = TransferContent.parse(m.content)
                if (transfer != null) {
                    fields.add("amount" to transfer.yuan())
                    if (transfer.note.isNotBlank()) fields.add("note" to transfer.note)
                    fields.add("status" to transfer.statusWord())
                } else if (m.content.isNotBlank()) {
                    fields.add("note" to m.content)
                }
            }
            MessageKind.LOCATION -> {
                fields.add("type" to "location")
                val place = LocationContent.parse(m.content) ?: return null
                fields.add("name" to place.name)
                if (place.address.isNotBlank()) fields.add("address" to place.address)
            }
            MessageKind.MUSIC -> {
                fields.add("type" to "music")
                val song = MusicContent.parse(m.content) ?: return null
                fields.add("title" to song.title)
                if (song.artist.isNotBlank()) fields.add("artist" to song.artist)
                if (song.note.isNotBlank()) fields.add("note" to song.note)
            }
            MessageKind.SILENT -> {
                fields.add("type" to "silent")
                fields.add("thought" to text)
            }
            else -> return null
        }
        return json(fields)
    }

    private fun json(fields: List<Pair<String, String>>): String =
        fields.joinToString(",", "{", "}") {
            quote(it.first) + ":" + (if (it.first in numberFields) it.second else quote(it.second))
        }

    fun quote(s: String): String {
        val sb = StringBuilder(s.length + 2)
        sb.append('"')
        for (ch in s) {
            when {
                ch == '"' -> sb.append("\\\"")
                ch == '\\' -> sb.append("\\\\")
                ch == '\n' -> sb.append("\\n")
                ch == '\r' -> sb.append("\\r")
                ch == '\t' -> sb.append("\\t")
                ch < ' ' -> sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                else -> sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }
}
