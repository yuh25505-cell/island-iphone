package com.island.phone.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update

@Dao
interface MessageDao {
    @Insert
    suspend fun insert(message: MessageEntity): Long

    @Insert
    suspend fun insertAll(messages: List<MessageEntity>): List<Long>

    @Update
    suspend fun update(message: MessageEntity)

    @Query("DELETE FROM messages WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM messages WHERE sessionId = :sessionId")
    suspend fun deleteBySession(sessionId: Long)

    @Query("DELETE FROM messages WHERE charId = :charId")
    suspend fun deleteByChar(charId: Long)

    @Query("DELETE FROM messages")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM messages WHERE sessionId = :sessionId")
    suspend fun countBySession(sessionId: Long): Int

    @Query("SELECT COUNT(*) FROM messages WHERE charId = :charId")
    suspend fun countByChar(charId: Long): Int

    @Query(
        "SELECT * FROM messages WHERE sessionId = :sessionId " +
            "ORDER BY createdAt DESC, id DESC LIMIT :limit",
    )
    suspend fun latestBySession(sessionId: Long, limit: Int): List<MessageEntity>

    @Query(
        "SELECT * FROM messages WHERE sessionId = :sessionId " +
            "AND (createdAt < :beforeTime OR (createdAt = :beforeTime AND id < :beforeId)) " +
            "ORDER BY createdAt DESC, id DESC LIMIT :limit",
    )
    suspend fun olderBySession(
        sessionId: Long,
        beforeTime: Long,
        beforeId: Long,
        limit: Int,
    ): List<MessageEntity>

    @Query(
        "SELECT * FROM messages WHERE charId = :charId " +
            "ORDER BY createdAt DESC, id DESC LIMIT :limit",
    )
    suspend fun latestByChar(charId: Long, limit: Int): List<MessageEntity>

    @Query(
        "SELECT * FROM messages WHERE charId = :charId " +
            "AND (createdAt < :beforeTime OR (createdAt = :beforeTime AND id < :beforeId)) " +
            "ORDER BY createdAt DESC, id DESC LIMIT :limit",
    )
    suspend fun olderByChar(
        charId: Long,
        beforeTime: Long,
        beforeId: Long,
        limit: Int,
    ): List<MessageEntity>

    // 记忆总结用：这个角色在一段消息编号范围里的消息，旧的在前、新的在后
    @Query(
        "SELECT * FROM messages WHERE charId = :charId AND id >= :fromId AND id <= :toId " +
            "ORDER BY createdAt ASC, id ASC LIMIT :limit",
    )
    suspend fun rangeByChar(charId: Long, fromId: Long, toId: Long, limit: Int): List<MessageEntity>

    // 以下是对话页用的（P9-1b）：只按会话内序号 seq 翻页，新的在前
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY seq DESC LIMIT :limit")
    suspend fun latestInConversation(conversationId: Long, limit: Int): List<MessageEntity>

    @Query(
        "SELECT * FROM messages WHERE conversationId = :conversationId AND seq < :beforeSeq " +
            "ORDER BY seq DESC LIMIT :limit",
    )
    suspend fun olderInConversation(conversationId: Long, beforeSeq: Long, limit: Int): List<MessageEntity>

    @Query("SELECT COALESCE(MAX(seq), 0) FROM messages WHERE conversationId = :conversationId")
    suspend fun maxSeq(conversationId: Long): Long

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY seq DESC LIMIT 1")
    suspend fun lastInConversation(conversationId: Long): MessageEntity?

    @Query("SELECT * FROM messages WHERE id = :id")
    suspend fun byId(id: Long): MessageEntity?

    // 清空聊天时，把这个会话里图片消息的文件路径取出来一起删文件
    @Query("SELECT filePath FROM messages WHERE conversationId = :conversationId AND filePath IS NOT NULL")
    suspend fun filePathsInConversation(conversationId: Long): List<String>
}
