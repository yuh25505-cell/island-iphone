package com.island.phone.data.db.chat

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// 会话类型
object ConversationType {
    const val PRIVATE = 0
    const val GROUP = 1
}

// 一个会话一行。最后一条消息的预览文字在写消息时就算好存在这里，列表不去翻消息表
@Entity(
    tableName = "conversations",
    indices = [
        Index(value = ["type", "targetId"], unique = true),
        Index(value = ["pinned", "lastActiveAt"]),
    ],
)
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: Int,
    // 私聊是角色编号，群聊是群编号
    val targetId: Long,
    val pinned: Boolean = false,
    val pinnedAt: Long = 0,
    val lastMessageId: Long = 0,
    val lastPreview: String = "",
    val lastActiveAt: Long,
    val unreadCount: Int = 0,
    val createdAt: Long,
)

// 每个会话一份的设置。数字类的设置没填就是空，代码里不写死默认数字
// autoReplyDueAt：自动回复倒计时的到点时间（毫秒），没有在计时就是空
// stickerMode / stickerGroups：角色能发哪些表情包（见 StickerScope），默认全部都能发
// humanTyping：模拟真人打字速度，默认开
@Entity(tableName = "chat_settings")
data class ChatSettingsEntity(
    @PrimaryKey val conversationId: Long,
    val contextCount: Int? = null,
    val writeMemory: Boolean = true,
    val autoReply: Boolean = false,
    val autoReplySeconds: Int? = null,
    val showSilentThought: Boolean = true,
    val autoReplyDueAt: Long? = null,
    val stickerMode: Int = 0,
    val stickerGroups: String = "",
    val humanTyping: Boolean = true,
)

// 会话列表一行：会话本身加对方的名字和头像（私聊从角色表里取）
data class ConversationRow(
    @Embedded val conversation: ConversationEntity,
    val name: String?,
    val avatarPath: String?,
)
