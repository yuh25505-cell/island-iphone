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

    @Query("SELECT id FROM conversations WHERE type = :type AND targetId = :targetId")
    suspend fun idOf(type: Int, targetId: Long): Long?

    @Query(
        "SELECT c.*, ch.name AS name, ch.avatarPath AS avatarPath FROM conversations c " +
            "LEFT JOIN characters ch ON c.type = 0 AND ch.id = c.targetId " +
            "ORDER BY c.lastActiveAt DESC, c.id DESC",
    )
    suspend fun rows(): List<ConversationRow>

    @Query("SELECT targetId FROM conversations WHERE type = :type")
    suspend fun targetIds(type: Int): List<Long>

    @Query("SELECT COUNT(*) FROM conversations WHERE pinned = 1")
    suspend fun pinnedCount(): Int

    @Query("UPDATE conversations SET pinned = :pinned, pinnedAt = :now WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean, now: Long)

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
