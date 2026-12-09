package com.island.phone.data.db.memory

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// 阶段总结。模型建议版和用户编辑版分开存，用户改过的不能被自动更新直接覆盖
@Entity(
    tableName = "memory_summaries",
    indices = [Index(value = ["ownerScope", "ownerId"])],
)
data class MemorySummaryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerScope: Int,
    val ownerId: Long,
    val sourceApp: String,
    val title: String,
    val modelText: String,
    val userText: String? = null,
    val confirmed: Boolean = false,
    val coverStart: Long? = null,
    val coverEnd: Long? = null,
    val eventMemoryIds: String = "[]",
    val createdAt: Long,
    val updatedAt: Long,
)

// 总结、向量化、重排的任务队列。失败了保留模型原始回复，等下次重试
@Entity(
    tableName = "memory_tasks",
    indices = [Index(value = ["status", "nextRetryAt"])],
)
data class MemoryTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskType: Int,
    val payload: String,
    val status: Int = MemoryTaskStatus.PENDING,
    val retryCount: Int = 0,
    val nextRetryAt: Long = 0,
    val errorReason: String? = null,
    val rawResponse: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

// 谁拥有、谁可读、在哪些 App 和场景可读、是否可写回
@Entity(
    tableName = "memory_access_grants",
    indices = [
        Index(value = ["ownerScope", "ownerId"]),
        Index(value = ["readerScope", "readerId"]),
    ],
)
data class MemoryAccessGrantEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerScope: Int,
    val ownerId: Long,
    val readerScope: Int,
    val readerId: Long,
    val apps: String = "[]",
    val scenes: String = "[]",
    val canWriteBack: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
)

// 每一轮生成实际用了哪些记忆、为什么被选中或被过滤。
// queryText 是这一轮的查询词，sceneId 是这一轮的场景（数据库第 18 版新增，老回执是空字符串）
@Entity(
    tableName = "memory_recall_receipts",
    indices = [
        Index(value = ["requestId"]),
        Index(value = ["memoryId"]),
    ],
)
data class MemoryRecallReceiptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val requestId: String,
    val memoryId: Long,
    val rankNo: Int,
    val score: Double,
    val picked: Boolean,
    val reason: String,
    val createdAt: Long,
    val queryText: String = "",
    val sceneId: String = "",
)

// 每个来源已经总结到哪里。总结成功了才往前推
@Entity(tableName = "memory_watermarks")
data class MemoryWatermarkEntity(
    @PrimaryKey val sourceKey: String,
    val lastRecordId: Long,
    val lastTime: Long,
    val updatedAt: Long,
)

// 每条记忆编辑、合并、拆分之前的旧版本，只留最近 5 个，用来撤销
@Entity(
    tableName = "memory_versions",
    indices = [Index(value = ["memoryId"])],
)
data class MemoryVersionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val memoryId: Long,
    val versionNo: Int,
    val snapshotJson: String,
    val reason: Int,
    val savedAt: Long,
)
