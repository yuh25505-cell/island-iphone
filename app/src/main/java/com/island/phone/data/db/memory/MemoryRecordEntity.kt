package com.island.phone.data.db.memory

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

// 一条记忆。时间都存毫秒时间戳，再加时区名和精度，不存格式化好的文字。
// 人物、地点、主题、关联记忆都存成 JSON 数组文字。
@Entity(
    tableName = "memory_records",
    indices = [
        Index(value = ["ownerScope", "ownerId"]),
        Index(value = ["sourceApp"]),
        Index(value = ["eventTimeStart"]),
        Index(value = ["status"]),
        Index(value = ["memoryType"]),
        Index(value = ["contentHash"]),
    ],
)
data class MemoryRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerScope: Int,
    val ownerId: Long,
    val visibility: Int,
    val sourceApp: String,
    val sourceType: String,
    val eventTimeStart: Long? = null,
    val eventTimeEnd: Long? = null,
    val recordedAt: Long,
    val updatedAt: Long,
    val timePrecision: Int,
    val timezone: String,
    val content: String,
    val summary: String,
    val peopleIds: String = "[]",
    val placeIds: String = "[]",
    val topicTags: String = "[]",
    val importance: Int,
    val confidence: Double,
    val memoryType: Int,
    val status: Int = MemoryStatus.ACTIVE,
    val validFrom: Long? = null,
    val validTo: Long? = null,
    val embeddingModelId: String? = null,
    val embeddingVersion: Int = 0,
    val contentHash: String,
    val supersedesId: Long? = null,
    val relatedMemoryIds: String = "[]",
    val editedByUser: Boolean = false,
    val version: Int = 1,
    // 以下六项是 0.1.222（数据库第 17 版）加的，存校验那一步算出来、原来没地方放的东西
    // 当时的感受，单独放，不混进正文
    val feeling: String? = null,
    // 事件时间的依据：模型写的依据，或 source_time（用来源时间补的）、unknown（日期认不出）
    val timeBasis: String = "",
    // 模型写了一句认不出的日期（比如「某年春天」），原话留在这里，不编成具体日期
    val rawTimeText: String? = null,
    // 有日期的约定，等日历做好后回填提醒
    val needsCalendarLink: Boolean = false,
    // 约定的内容：JSON 数组 [说明, 到期日原话]，没有到期日第二项是空字符串；不是约定就是空
    val commitmentData: String? = null,
    // 模型写的「不确定的地方」，多句用「；」连起来；状态是「待确认」时给人看为什么待确认
    val uncertainty: String? = null,
)

// 向量单独一张表，查记忆列表时不会把向量读出来。
// 同一条记忆可以同时有不同模型的向量（换模型重建时旧向量继续可用），所以记忆 + 模型不能重复
@Entity(
    tableName = "memory_embeddings",
    indices = [
        Index(value = ["memoryId", "modelId"], unique = true),
        Index(value = ["modelId", "stale"]),
    ],
)
data class MemoryEmbeddingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val memoryId: Long,
    val modelId: String,
    val dimension: Int,
    val version: Int,
    val vector: ByteArray,
    val createdAt: Long,
    val stale: Boolean = false,
)

// 记忆和原始消息/事件的关系。来源 ID 用文字存，不同 App 的 ID 格式不一样
@Entity(
    tableName = "memory_sources",
    indices = [
        Index(value = ["memoryId"]),
        Index(value = ["sourceApp", "sourceRecordId"]),
    ],
)
data class MemorySourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val memoryId: Long,
    val sourceApp: String,
    val sourceRecordId: String,
    val role: Int = MemorySourceRole.ORIGINAL,
)

// 记忆之间的关系，有方向：从 fromId 指向 toId
@Entity(
    tableName = "memory_links",
    indices = [
        Index(value = ["fromId"]),
        Index(value = ["toId"]),
    ],
)
data class MemoryLinkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fromId: Long,
    val toId: Long,
    val linkType: Int,
)

// 全文检索索引。rowid 就是记忆的 id，tokens 是用「两个字一组」切好的正文和摘要
@Fts4
@Entity(tableName = "memory_fts")
data class MemoryFtsEntity(
    @PrimaryKey @ColumnInfo(name = "rowid") val rowId: Long,
    val tokens: String,
)
