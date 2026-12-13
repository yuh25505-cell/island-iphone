package com.island.phone.data.db.chat

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface ConversationDao {
    // 同一个对象已经有会话时返回 -1，不重复建
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(conversation: ConversationEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSettings(settings: ChatSettingsEntity)

    @Query("SELECT * FROM chat_settings WHERE conversationId = :id")
    suspend fun settingsOf(id: Long): ChatSettingsEntity?

    // 改角色能发哪些表情包（模式加选中的分组）
    @Query("UPDATE chat_settings SET stickerMode = :mode, stickerGroups = :groups WHERE conversationId = :id")
    suspend fun updateStickerScope(id: Long, mode: Int, groups: String)

    // 开关模拟真人打字速度
    @Query("UPDATE chat_settings SET humanTyping = :enabled WHERE conversationId = :id")
    suspend fun updateHumanTyping(id: Long, enabled: Boolean)

    // 改自动回复的开关和等待秒数，同时清掉旧的到点时间
    @Query(
        "UPDATE chat_settings SET autoReply = :enabled, autoReplySeconds = :seconds, autoReplyDueAt = NULL " +
            "WHERE conversationId = :id",
    )
    suspend fun updateAutoReply(id: Long, enabled: Boolean, seconds: Int?)

    @Query("UPDATE chat_settings SET autoReplyDueAt = :dueAt WHERE conversationId = :id")
    suspend fun setAutoReplyDueAt(id: Long, dueAt: Long?)

    // 到点时抢一下：到点时间还是 :dueAt 就清掉并返回 1，已经被别的路抢先清掉了返回 0（计时器、系统闹钟、后台任务三路只会有一路真的去回复）
    @Query("UPDATE chat_settings SET autoReplyDueAt = NULL WHERE conversationId = :id AND autoReplyDueAt = :dueAt")
    suspend fun claimAutoReplyDue(id: Long, dueAt: Long): Int

    // 开着自动回复、倒计时还没走完的会话，重启软件时把倒计时接上
    @Query("SELECT * FROM chat_settings WHERE autoReply = 1 AND autoReplyDueAt IS NOT NULL")
    suspend fun pendingAutoReplies(): List<ChatSettingsEntity>

    @Query("SELECT id FROM conversations WHERE type = :type AND targetId = :targetId")
    suspend fun idOf(type: Int, targetId: Long): Long?

    @Query(
        "SELECT c.*, ch.name AS name, ch.avatarPath AS avatarPath FROM conversations c " +
            "LEFT JOIN characters ch ON c.type = 0 AND ch.id = c.targetId " +
            "ORDER BY c.lastActiveAt DESC, c.id DESC",
    )
    suspend fun rows(): List<ConversationRow>

    // 对话页顶部用：一个会话加对方的名字和头像
    @Query(
        "SELECT c.*, ch.name AS name, ch.avatarPath AS avatarPath FROM conversations c " +
            "LEFT JOIN characters ch ON c.type = 0 AND ch.id = c.targetId " +
            "WHERE c.id = :id",
    )
    suspend fun rowById(id: Long): ConversationRow?

    @Query("SELECT targetId FROM conversations WHERE type = :type")
    suspend fun targetIds(type: Int): List<Long>

    @Query("SELECT COUNT(*) FROM conversations WHERE pinned = 1")
    suspend fun pinnedCount(): Int

    @Query("UPDATE conversations SET pinned = :pinned, pinnedAt = :now WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean, now: Long)

    // 发了新消息：最后一条、预览、最后活动时间一起改
    @Query(
        "UPDATE conversations SET lastMessageId = :messageId, lastPreview = :preview, lastActiveAt = :at " +
            "WHERE id = :id",
    )
    suspend fun updateLast(id: Long, messageId: Long, preview: String, at: Long)

    // 撤回、删除、清空后只重算预览，不改最后活动时间（列表顺序不跳）
    @Query("UPDATE conversations SET lastMessageId = :messageId, lastPreview = :preview WHERE id = :id")
    suspend fun updatePreview(id: Long, messageId: Long, preview: String)

    // 对话页可见并在最底下时清零未读；返回改了几行，0 就是本来就没有未读
    @Query("UPDATE conversations SET unreadCount = 0 WHERE id = :id AND unreadCount > 0")
    suspend fun clearUnread(id: Long): Int

    // 回复到了而对话页不可见时加未读
    @Query("UPDATE conversations SET unreadCount = unreadCount + :count WHERE id = :id")
    suspend fun addUnread(id: Long, count: Int)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: Long)

    @Query("DELETE FROM chat_settings WHERE conversationId = :id")
    suspend fun deleteSettings(id: Long)

    @Query("DELETE FROM messages WHERE conversationId = :id")
    suspend fun deleteMessages(id: Long)

    // 记忆来源是这个会话里消息的那些记忆（来源编号存的是消息编号的文字）
    @Query(
        "SELECT DISTINCT memoryId FROM memory_sources WHERE sourceApp IN ('chat', 'group') " +
            "AND sourceRecordId IN (SELECT CAST(id AS TEXT) FROM messages WHERE conversationId = :id)",
    )
    suspend fun memoryIdsOf(id: Long): List<Long>

    @Query(
        "DELETE FROM memory_sources WHERE sourceApp IN ('chat', 'group') " +
            "AND sourceRecordId IN (SELECT CAST(id AS TEXT) FROM messages WHERE conversationId = :id)",
    )
    suspend fun deleteMemorySourcesOf(id: Long)

    @Query("SELECT COUNT(*) FROM memory_sources WHERE memoryId = :memoryId")
    suspend fun sourceCount(memoryId: Long): Int
}
