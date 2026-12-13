package com.island.phone.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object SenderType {
    const val USER = 0
    const val CHAR = 1
    const val SYSTEM = 2
}

object MessageKind {
    const val TEXT = 0
    const val IMAGE = 1
    const val STICKER = 2
    const val VOICE = 3
    const val TRANSFER = 4

    // 已撤回（0.1.242）：原文还留在 content 里，界面只显示一行「撤回了一条消息」
    const val RECALLED = 5

    // 已读不回（0.1.247）：content 里是 TA 的内心活动，界面只显示一行「已读不回」
    const val SILENT = 6

    // 位置、拍一拍、分享歌曲（0.1.304）：content 的写法见 data/repo/ChatCardContent
    const val LOCATION = 7
    const val PAT = 8
    const val MUSIC = 9
}

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["charId", "createdAt", "id"]),
        Index(value = ["sessionId", "createdAt", "id"]),
        Index(value = ["conversationId", "seq"]),
    ],
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val charId: Long,
    val sessionId: Long,
    val senderType: Int,
    val kind: Int,
    val content: String,
    val filePath: String? = null,
    val createdAt: Long,
    // 以下两项是 0.1.241（数据库第 19 版）加的：所属会话；会话内递增序号（分页和排序只认它，不认时间）
    val conversationId: Long = 0,
    val seq: Long = 0,
    // 0.1.243（数据库第 20 版）加的：这条消息引用的那条消息的编号，0 表示没引用
    val quotedId: Long = 0,
)
