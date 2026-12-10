package com.island.phone.data.db

import androidx.room.Entity
import androidx.room.Index

// 聊天搜索用的索引（P9-1b 第三批）：每条文字消息切成「两个字一组」，一组存一行。
// 搜索词也切成两个字一组，几组都命中的消息才算搜到。切法用 core/text 里的公共工具
@Entity(
    tableName = "chat_search_index",
    primaryKeys = ["messageId", "gram"],
    indices = [Index(value = ["conversationId", "gram"])],
)
class ChatSearchEntity(
    val messageId: Long,
    val conversationId: Long,
    val gram: String,
)
