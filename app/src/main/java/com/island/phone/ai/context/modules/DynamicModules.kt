package com.island.phone.ai.context.modules

import com.island.phone.ai.context.ContextBlock
import com.island.phone.ai.context.ContextBlockKind
import com.island.phone.ai.context.ContextReadRequest
import com.island.phone.ai.context.ContextScenes
import com.island.phone.ai.context.SkipReason
import com.island.phone.ai.prompt.DriveKind
import com.island.phone.ai.prompt.DriveLevels
import com.island.phone.data.db.MessageKind
import com.island.phone.data.db.SenderType
import java.time.Instant
import java.time.ZoneId

// 时间与上次对话：现在几点星期几（用手机所在时区）、距离上次聊天过了多久、最后一条是谁发的。
// 相遇场景只给现在几点星期几，不带「上次聊天」那一行（面对面不是在聊天）
class TimeAndLastTalkModule(private val zone: () -> ZoneId = { ZoneId.systemDefault() }) : ContextModule {
    override val kind = ContextBlockKind.TIME_AND_LAST_TALK

    override suspend fun read(request: ContextReadRequest, env: ContextEnv): List<ContextBlock> {
        val charId = request.characterId
        val charName = charId?.let { env.data.character(it)?.name }
        val lines = ArrayList<String>()
        lines.add((if (charName != null) charName + "那里：" else "现在：") + stamp(env.now))
        if (charId != null && request.sceneId != ContextScenes.MEET) {
            val last = env.data.lastMessage(charId)
            if (last != null && last.senderType != SenderType.SYSTEM) {
                val who = if (last.senderType == SenderType.CHAR) {
                    charName ?: "对方"
                } else {
                    env.data.persona(request.userPersonaId)?.name ?: "对方"
                }
                lines.add("上次聊天：" + ago(env.now - last.createdAt) + "，最后一条是" + who + "发的：" + preview(last.kind, last.content))
            }
        }
        return listOf(
            ContextBlock.of(kind, lines.joinToString("\n"), "clock+messages", env.now, ownerCharacterId = charId),
        )
    }

    private fun stamp(now: Long): String {
        val t = Instant.ofEpochMilli(now).atZone(zone())
        val week = WEEK[t.dayOfWeek.value - 1]
        return "${t.year}-${two(t.monthValue)}-${two(t.dayOfMonth)} $week ${two(t.hour)}:${two(t.minute)}"
    }

    private fun two(n: Int) = n.toString().padStart(2, '0')

    private fun ago(ms: Long): String {
        val v = if (ms < 0) 0 else ms
        return when {
            v < 60_000L -> "刚刚"
            v < 3_600_000L -> "${v / 60_000L}分钟前"
            v < 86_400_000L -> "${v / 3_600_000L}小时前"
            else -> "${v / 86_400_000L}天前"
        }
    }

    private fun preview(messageKind: Int, content: String): String = when (messageKind) {
        MessageKind.IMAGE -> "（图片）"
        MessageKind.STICKER -> "（表情包）"
        MessageKind.VOICE -> "（语音）"
        MessageKind.TRANSFER -> "（转账）"
        else -> {
            val t = content.trim().replace("\n", " ")
            if (t.length > PREVIEW_MAX) t.take(PREVIEW_MAX) + "…" else t
        }
    }

    companion object {
        private const val PREVIEW_MAX = 30
        private val WEEK = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    }
}

// 内在驱动的数据来源。内在驱动做好之前用 NoDriveSource：永远是关闭的
interface DriveSource {
    suspend fun enabled(characterId: Long): Boolean

    suspend fun values(characterId: Long): Map<DriveKind, Int>

    suspend fun thoughts(characterId: Long): List<String>
}

object NoDriveSource : DriveSource {
    override suspend fun enabled(characterId: Long) = false

    override suspend fun values(characterId: Long): Map<DriveKind, Int> = emptyMap()

    override suspend fun thoughts(characterId: Long): List<String> = emptyList()
}

// 内在驱动：默认关闭，开了才读；数值先换成五档文字，模型看不到数字
class InnerDriveModule(private val source: DriveSource = NoDriveSource) : ContextModule {
    override val kind = ContextBlockKind.INNER_DRIVE

    override suspend fun read(request: ContextReadRequest, env: ContextEnv): List<ContextBlock> {
        val charId = request.characterId
            ?: return listOf(ContextBlock.skipped(kind, SkipReason.EMPTY, "没有指定角色", "drive", env.now))
        if (!source.enabled(charId)) {
            return listOf(
                ContextBlock.skipped(kind, SkipReason.SWITCHED_OFF, "内在驱动没有开启", "drive", env.now, ownerCharacterId = charId),
            )
        }
        val text = DriveLevels.render(source.values(charId), source.thoughts(charId))
        return listOf(ContextBlock.of(kind, text, "drive", env.now, ownerCharacterId = charId))
    }
}
