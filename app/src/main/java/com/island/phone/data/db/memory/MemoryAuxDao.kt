package com.island.phone.data.db.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

// 一次检索在屿年「检索调试」列表里的一行：哪一次、什么时候、注入了几条、一共查到几条、哪个场景（老回执是空）
data class RecallRequestRow(
    val requestId: String,
    val lastAt: Long,
    val pickedCount: Int,
    val totalCount: Int,
    val sceneId: String,
)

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

    @Query("SELECT * FROM memory_summaries WHERE id = :id")
    suspend fun summaryById(id: Long): MemorySummaryEntity?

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

    @Query("SELECT COUNT(*) FROM memory_tasks WHERE taskType = :taskType AND status = :status")
    suspend fun countTasksOfType(taskType: Int, status: Int): Int

    @Query("DELETE FROM memory_tasks WHERE taskType = :taskType AND status IN (:statuses)")
    suspend fun deleteTasksOfType(taskType: Int, statuses: List<Int>)

    @Query("DELETE FROM memory_tasks WHERE id = :id")
    suspend fun deleteTask(id: Long)

    // 某一种任务里处于某个状态的，按先来后到取前几条（屿年向量页的失败队列用）
    @Query(
        "SELECT * FROM memory_tasks WHERE taskType = :taskType AND status = :status " +
            "ORDER BY id ASC LIMIT :limit",
    )
    suspend fun tasksOfTypeAndStatus(taskType: Int, status: Int, limit: Int): List<MemoryTaskEntity>

    // ---------- 换向量模型重建（P7-4） ----------

    @Query("SELECT COUNT(*) FROM memory_records WHERE status != :deleted")
    suspend fun countAliveRecords(deleted: Int): Int

    @Query("SELECT COUNT(DISTINCT memoryId) FROM memory_embeddings WHERE modelId = :modelId AND stale = 0")
    suspend fun countFreshVectors(modelId: String): Int

    // 还没有这个模型向量的记忆编号，按编号从小到大分页取
    @Query(
        "SELECT id FROM memory_records WHERE status != :deleted AND id > :afterId AND id NOT IN " +
            "(SELECT memoryId FROM memory_embeddings WHERE modelId = :modelId AND stale = 0) " +
            "ORDER BY id ASC LIMIT :limit",
    )
    suspend fun recordIdsWithoutVector(modelId: String, deleted: Int, afterId: Long, limit: Int): List<Long>

    // 抽样：按一个固定的打散顺序取几条，每次抽到的一样
    @Query(
        "SELECT memoryId FROM memory_embeddings WHERE modelId = :modelId AND stale = 0 " +
            "ORDER BY (memoryId * 7919) % 10007 ASC, memoryId ASC LIMIT :limit",
    )
    suspend fun sampleVectorMemoryIds(modelId: String, limit: Int): List<Long>

    @Query("DELETE FROM memory_embeddings WHERE modelId = :modelId")
    suspend fun deleteVectorsOfModel(modelId: String)

    @Query("DELETE FROM memory_embeddings WHERE modelId != :modelId")
    suspend fun deleteVectorsExceptModel(modelId: String)

    // ---------- 屿年向量页（P8-3） ----------

    // 这个归属对象（一个角色）名下没删除的记忆条数
    @Query(
        "SELECT COUNT(*) FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId " +
            "AND status != :deleted",
    )
    suspend fun countAliveOfOwner(scope: Int, ownerId: Long, deleted: Int): Int

    // 这个归属对象名下已经有这个模型、没过期向量的记忆条数
    @Query(
        "SELECT COUNT(*) FROM memory_records r WHERE r.ownerScope = :scope AND r.ownerId = :ownerId " +
            "AND r.status != :deleted AND EXISTS (SELECT 1 FROM memory_embeddings e " +
            "WHERE e.memoryId = r.id AND e.modelId = :modelId AND e.stale = 0)",
    )
    suspend fun countWithVectorOfOwner(scope: Int, ownerId: Long, deleted: Int, modelId: String): Int

    // 这个归属对象名下没删除的记忆编号，按编号从小到大分页取
    @Query(
        "SELECT id FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId " +
            "AND status != :deleted AND id > :afterId ORDER BY id ASC LIMIT :limit",
    )
    suspend fun aliveIdsOfOwner(scope: Int, ownerId: Long, deleted: Int, afterId: Long, limit: Int): List<Long>

    // 所有没删除的记忆编号，按编号从小到大分页取
    @Query("SELECT id FROM memory_records WHERE status != :deleted AND id > :afterId ORDER BY id ASC LIMIT :limit")
    suspend fun aliveIds(deleted: Int, afterId: Long, limit: Int): List<Long>

    // 把这个归属对象名下所有记忆的向量标成过期（重建前用，过期的不参与检索）
    @Query(
        "UPDATE memory_embeddings SET stale = 1 WHERE memoryId IN " +
            "(SELECT id FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId)",
    )
    suspend fun markOwnerVectorsStale(scope: Int, ownerId: Long)

    @Query("UPDATE memory_embeddings SET stale = 1")
    suspend fun markAllVectorsStale()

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

    // 屿年「检索调试」列表（P8-6）：这个归属对象（一个角色）名下的记忆被检索过的每一次，最近的在前
    @Query(
        "SELECT requestId, MAX(createdAt) AS lastAt, SUM(picked) AS pickedCount, COUNT(*) AS totalCount, " +
            "MAX(sceneId) AS sceneId " +
            "FROM memory_recall_receipts WHERE memoryId IN " +
            "(SELECT id FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId) " +
            "GROUP BY requestId ORDER BY lastAt DESC LIMIT :limit",
    )
    suspend fun recentRecallRequests(scope: Int, ownerId: Long, limit: Int): List<RecallRequestRow>

    // ---------- 水位 ----------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveWatermark(watermark: MemoryWatermarkEntity)

    @Query("SELECT * FROM memory_watermarks WHERE sourceKey = :sourceKey")
    suspend fun watermarkOf(sourceKey: String): MemoryWatermarkEntity?
}
