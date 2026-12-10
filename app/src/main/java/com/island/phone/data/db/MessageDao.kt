package com.island.phone.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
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

    // 自动总结用：这个角色在水位之后还没总结的消息（文字、图片、表情、语音、转账，不含撤回和已读不回）的条数和范围
    @Query(
        "SELECT COUNT(*) AS count, COALESCE(MIN(id), 0) AS minId, COALESCE(MAX(id), 0) AS maxId, " +
            "COALESCE(MIN(createdAt), 0) AS minTime, COALESCE(MAX(createdAt), 0) AS maxTime " +
            "FROM messages WHERE charId = :charId AND id > :afterId AND kind <= 4",
    )
    suspend fun unsummarizedOfChar(charId: Long, afterId: Long): UnsummarizedRange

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

    // 以下是聊天搜索用的（P9-1b 第三批）
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGrams(grams: List<ChatSearchEntity>)

    @Query("DELETE FROM chat_search_index WHERE messageId = :messageId")
    suspend fun deleteGramsOfMessage(messageId: Long)

    @Query("DELETE FROM chat_search_index WHERE conversationId = :conversationId")
    suspend fun deleteGramsOfConversation(conversationId: Long)

    // 两组以上：每一组都命中的消息编号，新的在前
    @Query(
        "SELECT messageId FROM chat_search_index WHERE conversationId = :conversationId AND gram IN (:grams) " +
            "GROUP BY messageId HAVING COUNT(*) = :count ORDER BY messageId DESC LIMIT :limit",
    )
    suspend fun idsMatchingAll(conversationId: Long, grams: List<String>, count: Int, limit: Int): List<Long>

    @Query("SELECT * FROM messages WHERE id IN (:ids) AND kind = :kind ORDER BY seq DESC")
    suspend fun textByIds(ids: List<Long>, kind: Int): List<MessageEntity>

    // 搜索词只有一组（一两个字或一个英文词）时，直接找包含它的文字消息
    @Query(
        "SELECT * FROM messages WHERE conversationId = :conversationId AND kind = :kind " +
            "AND instr(lower(content), lower(:text)) > 0 ORDER BY seq DESC LIMIT :limit",
    )
    suspend fun textContaining(conversationId: Long, kind: Int, text: String, limit: Int): List<MessageEntity>
}

// 还没总结的消息：条数、最小和最大消息编号、最早和最晚的时间（没有消息时都是 0）
data class UnsummarizedRange(
    val count: Int,
    val minId: Long,
    val maxId: Long,
    val minTime: Long,
    val maxTime: Long,
)
