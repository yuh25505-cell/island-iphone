package com.island.phone.data.db.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

// 阶段总结、任务队列、授权、召回回执、水位的存取
@Dao
interface MemoryAuxDao {

    // ---------- 阶段总结 ----------

    @Insert
    suspend fun insertSummary(summary: MemorySummaryEntity): Long

    @Update
    suspend fun updateSummary(summary: MemorySummaryEntity)

    @Query("DELETE FROM memory_summaries WHERE id = :id")
    suspend fun deleteSummary(id: Long)

    @Query(
        "SELECT * FROM memory_summaries WHERE ownerScope = :scope AND ownerId = :ownerId " +
            "ORDER BY COALESCE(coverStart, createdAt) DESC, id DESC",
    )
    suspend fun summariesOf(scope: Int, ownerId: Long): List<MemorySummaryEntity>

    // ---------- 任务队列 ----------

    @Insert
    suspend fun insertTask(task: MemoryTaskEntity): Long

    @Update
    suspend fun updateTask(task: MemoryTaskEntity)

    @Query("SELECT * FROM memory_tasks WHERE id = :id")
    suspend fun taskById(id: Long): MemoryTaskEntity?

    @Query(
        "SELECT * FROM memory_tasks WHERE status = :status AND nextRetryAt <= :now " +
            "ORDER BY nextRetryAt ASC, id ASC LIMIT :limit",
    )
    suspend fun dueTasks(status: Int, now: Long, limit: Int): List<MemoryTaskEntity>

    // 只取某一种任务（比如只取向量化），队列里别的任务不会被误取
    @Query(
        "SELECT * FROM memory_tasks WHERE taskType = :taskType AND status = :status AND nextRetryAt <= :now " +
            "ORDER BY nextRetryAt ASC, id ASC LIMIT :limit",
    )
    suspend fun dueTasksOfType(taskType: Int, status: Int, now: Long, limit: Int): List<MemoryTaskEntity>

    // 某一种任务里，内容里带指定文字的（比如阶段是「候选」的总结任务），按先来后到
    @Query(
        "SELECT * FROM memory_tasks WHERE taskType = :taskType AND status = :status AND payload LIKE :pattern " +
            "ORDER BY id ASC",
    )
    suspend fun tasksWithPayload(taskType: Int, status: Int, pattern: String): List<MemoryTaskEntity>

    // 某一种任务里，排得最早的下一次重试时间；没有在等的任务就是空
    @Query(
        "SELECT MIN(nextRetryAt) FROM memory_tasks WHERE taskType = :taskType AND status = :status",
    )
    suspend fun earliestRetryOfType(taskType: Int, status: Int): Long?

    @Query("SELECT COUNT(*) FROM memory_tasks WHERE status = :status")
    suspend fun countTasks(status: Int): Int

    @Query("DELETE FROM memory_tasks WHERE id = :id")
    suspend fun deleteTask(id: Long)

    // ---------- 授权 ----------

    @Insert
    suspend fun insertGrant(grant: MemoryAccessGrantEntity): Long

    @Update
    suspend fun updateGrant(grant: MemoryAccessGrantEntity)

    @Query("DELETE FROM memory_access_grants WHERE id = :id")
    suspend fun deleteGrant(id: Long)

    @Query("SELECT * FROM memory_access_grants WHERE ownerScope = :scope AND ownerId = :ownerId")
    suspend fun grantsOfOwner(scope: Int, ownerId: Long): List<MemoryAccessGrantEntity>

    @Query("SELECT * FROM memory_access_grants WHERE readerScope = :scope AND readerId = :readerId")
    suspend fun grantsForReader(scope: Int, readerId: Long): List<MemoryAccessGrantEntity>

    // ---------- 召回回执 ----------

    @Insert
    suspend fun insertReceipts(receipts: List<MemoryRecallReceiptEntity>)

    @Query("SELECT * FROM memory_recall_receipts WHERE requestId = :requestId ORDER BY rankNo ASC")
    suspend fun receiptsOf(requestId: String): List<MemoryRecallReceiptEntity>

    // ---------- 水位 ----------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveWatermark(watermark: MemoryWatermarkEntity)

    @Query("SELECT * FROM memory_watermarks WHERE sourceKey = :sourceKey")
    suspend fun watermarkOf(sourceKey: String): MemoryWatermarkEntity?
}
