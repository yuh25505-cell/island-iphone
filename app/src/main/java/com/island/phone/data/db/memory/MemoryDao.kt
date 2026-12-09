package com.island.phone.data.db.memory

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.island.phone.core.text.CjkBigramTokenizer

// 屿年记忆总览用的筛选条件（P8-1）。永远带「归属对象」条件，没有不分角色的列表。
// 4 是已删除，3 是已归档（和 MemoryStatus 一致）；总览里不显示已删除的，「向量待处理」不算已归档的。
// useIds 为 1 时只在 ids 这几条里找（搜索框有字时用，先用全文索引找出编号）
private const val OVERVIEW_WHERE =
    "ownerScope = :scope AND ownerId = :ownerId AND status != 4 " +
        "AND (:status IS NULL OR status = :status) " +
        "AND (:type IS NULL OR memoryType = :type) " +
        "AND (:sourceApp IS NULL OR sourceApp = :sourceApp) " +
        "AND (:since IS NULL OR recordedAt >= :since) " +
        "AND (:useIds = 0 OR id IN (:ids)) " +
        "AND (:noVector = 0 OR (status != 3 AND NOT EXISTS (" +
        "SELECT 1 FROM memory_embeddings e WHERE e.memoryId = memory_records.id AND e.stale = 0)))"

// 记忆正文、向量、来源、关联、全文索引、旧版本的存取。
// 写入和删除都在同一个事务里把相关的表一起处理。
@Dao
abstract class MemoryDao {

    // ---------- 记忆正文 ----------

    @Insert
    protected abstract suspend fun insertRecord(record: MemoryRecordEntity): Long

    @Update
    protected abstract suspend fun updateRecord(record: MemoryRecordEntity)

    @Query("SELECT * FROM memory_records WHERE id = :id")
    abstract suspend fun recordById(id: Long): MemoryRecordEntity?

    @Query(
        "SELECT * FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId " +
            "AND status = :status ORDER BY recordedAt DESC, id DESC LIMIT :limit OFFSET :offset",
    )
    abstract suspend fun listByOwner(
        scope: Int,
        ownerId: Long,
        status: Int,
        limit: Int,
        offset: Int,
    ): List<MemoryRecordEntity>

    // 某个归属对象（一个角色或一个群聊）名下、处于指定状态的全部记忆。写入时拿来和新记忆比对，只在同一个归属对象里比
    @Query(
        "SELECT * FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId " +
            "AND status IN (:statuses) ORDER BY id ASC",
    )
    abstract suspend fun recordsOfOwnerByStatus(scope: Int, ownerId: Long, statuses: List<Int>): List<MemoryRecordEntity>

    // 检索用：某个归属对象名下「这一轮能读」的记忆编号，只取编号不取正文。
    // 状态、番外小剧场、只在自己 App 里可读，都在这条查询里先挡掉（和 MemoryScopeRules 的判断一致）
    @Query(
        "SELECT id FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId " +
            "AND status IN (:statuses) AND sourceType NOT IN (:bannedTypes) " +
            "AND (visibility != :appScoped OR sourceApp = :appId) ORDER BY id ASC",
    )
    abstract suspend fun readableIdsOfOwner(
        scope: Int,
        ownerId: Long,
        statuses: List<Int>,
        bannedTypes: List<String>,
        appScoped: Int,
        appId: String,
    ): List<Long>

    @Query("SELECT COUNT(*) FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId")
    abstract suspend fun countByOwner(scope: Int, ownerId: Long): Int

    // 屿年总览：按事件时间从新到旧分页（没有事件时间的用记录时间），只取这个归属对象的
    @Query(
        "SELECT * FROM memory_records WHERE " + OVERVIEW_WHERE +
            " ORDER BY COALESCE(eventTimeStart, recordedAt) DESC, id DESC LIMIT :limit OFFSET :offset",
    )
    abstract suspend fun overviewPage(
        scope: Int,
        ownerId: Long,
        status: Int?,
        type: Int?,
        sourceApp: String?,
        since: Long?,
        noVector: Int,
        useIds: Int,
        ids: List<Long>,
        limit: Int,
        offset: Int,
    ): List<MemoryRecordEntity>

    @Query("SELECT COUNT(*) FROM memory_records WHERE " + OVERVIEW_WHERE)
    abstract suspend fun overviewCount(
        scope: Int,
        ownerId: Long,
        status: Int?,
        type: Int?,
        sourceApp: String?,
        since: Long?,
        noVector: Int,
        useIds: Int,
        ids: List<Long>,
    ): Int

    // 这个归属对象名下出现过的来源（筛选用）
    @Query(
        "SELECT DISTINCT sourceApp FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId " +
            "AND status != 4 ORDER BY sourceApp ASC",
    )
    abstract suspend fun sourceAppsOfOwner(scope: Int, ownerId: Long): List<String>

    @Query("SELECT * FROM memory_records WHERE id IN (:ids)")
    abstract suspend fun recordsByIds(ids: List<Long>): List<MemoryRecordEntity>

    @Query("SELECT * FROM memory_records WHERE sourceApp = :sourceApp ORDER BY id DESC LIMIT :limit")
    abstract suspend fun listBySourceApp(sourceApp: String, limit: Int): List<MemoryRecordEntity>

    @Query(
        "SELECT * FROM memory_records WHERE eventTimeStart >= :from AND eventTimeStart < :until " +
            "ORDER BY eventTimeStart ASC LIMIT :limit",
    )
    abstract suspend fun listByEventTime(from: Long, until: Long, limit: Int): List<MemoryRecordEntity>

    @Query("SELECT * FROM memory_records WHERE status = :status ORDER BY id DESC LIMIT :limit")
    abstract suspend fun listByStatus(status: Int, limit: Int): List<MemoryRecordEntity>

    @Query("SELECT * FROM memory_records WHERE memoryType = :memoryType ORDER BY id DESC LIMIT :limit")
    abstract suspend fun listByType(memoryType: Int, limit: Int): List<MemoryRecordEntity>

    @Query(
        "SELECT * FROM memory_records WHERE contentHash = :hash " +
            "AND ownerScope = :scope AND ownerId = :ownerId LIMIT 1",
    )
    abstract suspend fun findByHash(hash: String, scope: Int, ownerId: Long): MemoryRecordEntity?

    // 新增一条记忆，同时写入全文索引
    @Transaction
    open suspend fun insertRecordWithIndex(record: MemoryRecordEntity): Long {
        val id = insertRecord(record)
        saveFts(MemoryFtsEntity(rowId = id, tokens = ftsTextOf(record)))
        return id
    }

    // 修改一条记忆，同时把修改前的样子存成旧版本（只留最近 5 个），并重建全文索引
    @Transaction
    open suspend fun updateRecordWithIndex(
        record: MemoryRecordEntity,
        oldSnapshotJson: String?,
        reason: Int,
        now: Long,
    ) {
        if (oldSnapshotJson != null) {
            insertVersion(
                MemoryVersionEntity(
                    memoryId = record.id,
                    versionNo = record.version - 1,
                    snapshotJson = oldSnapshotJson,
                    reason = reason,
                    savedAt = now,
                ),
            )
            trimVersions(record.id, KEEP_VERSIONS)
        }
        updateRecord(record)
        saveFts(MemoryFtsEntity(rowId = record.id, tokens = ftsTextOf(record)))
    }

    // 删除一条记忆：正文、向量、来源、关联（两头）、全文索引、旧版本、召回回执一起删
    @Transaction
    open suspend fun deleteMemory(id: Long) {
        deleteEmbeddingsOf(id)
        deleteSourcesOf(id)
        deleteLinksOf(id)
        deleteFtsOf(id)
        deleteVersionsOf(id)
        deleteReceiptsOf(id)
        deleteRecordRow(id)
    }

    // 删除某个归属对象（比如一个角色）的全部记忆数据。角色删除时由清理登记处调用
    @Transaction
    open suspend fun deleteOwnerData(scope: Int, ownerId: Long, watermarkPrefix: String) {
        deleteEmbeddingsOfOwner(scope, ownerId)
        deleteSourcesOfOwner(scope, ownerId)
        deleteLinksOfOwner(scope, ownerId)
        deleteFtsOfOwner(scope, ownerId)
        deleteVersionsOfOwner(scope, ownerId)
        deleteReceiptsOfOwner(scope, ownerId)
        deleteRecordsOfOwner(scope, ownerId)
        deleteSummariesOfOwner(scope, ownerId)
        deleteGrantsOfOwner(scope, ownerId)
        deleteWatermarksByPrefix("$watermarkPrefix%")
    }

    private fun ftsTextOf(record: MemoryRecordEntity): String =
        CjkBigramTokenizer.tokenize(record.content + " " + record.summary)

    // ---------- 全文索引 ----------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun saveFts(entry: MemoryFtsEntity)

    // 用切好的查询语句找记忆 ID，查询语句用 CjkBigramTokenizer.matchQuery 生成
    @Query("SELECT rowid FROM memory_fts WHERE memory_fts MATCH :query LIMIT :limit")
    abstract suspend fun searchIds(query: String, limit: Int): List<Long>

    // 屿年搜索框用：只在某个归属对象名下（不含已删除）找，不会搜到别的角色的记忆
    @Query(
        "SELECT rowid FROM memory_fts WHERE memory_fts MATCH :query AND rowid IN " +
            "(SELECT id FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId AND status != 4) " +
            "LIMIT :limit",
    )
    abstract suspend fun searchOwnedIds(query: String, scope: Int, ownerId: Long, limit: Int): List<Long>

    @Query("DELETE FROM memory_fts WHERE rowid = :id")
    protected abstract suspend fun deleteFtsOf(id: Long)

    // ---------- 向量 ----------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveEmbedding(embedding: MemoryEmbeddingEntity): Long

    @Query("SELECT * FROM memory_embeddings WHERE memoryId = :memoryId")
    abstract suspend fun embeddingsOf(memoryId: Long): List<MemoryEmbeddingEntity>

    // 分批读取向量，给后面算余弦相似度用，不整库读进内存
    @Query(
        "SELECT * FROM memory_embeddings WHERE modelId = :modelId AND stale = 0 " +
            "AND id > :afterId ORDER BY id ASC LIMIT :limit",
    )
    abstract suspend fun embeddingBatch(modelId: String, afterId: Long, limit: Int): List<MemoryEmbeddingEntity>

    @Query("UPDATE memory_embeddings SET stale = 1 WHERE memoryId = :memoryId")
    abstract suspend fun markEmbeddingsStale(memoryId: Long)

    @Query("DELETE FROM memory_embeddings WHERE memoryId = :memoryId")
    protected abstract suspend fun deleteEmbeddingsOf(memoryId: Long)

    // ---------- 来源 ----------

    @Insert
    abstract suspend fun insertSources(sources: List<MemorySourceEntity>)

    @Query("SELECT * FROM memory_sources WHERE memoryId = :memoryId")
    abstract suspend fun sourcesOf(memoryId: Long): List<MemorySourceEntity>

    @Query("DELETE FROM memory_sources WHERE memoryId = :memoryId")
    protected abstract suspend fun deleteSourcesOf(memoryId: Long)

    // ---------- 关联 ----------

    @Insert
    abstract suspend fun insertLinks(links: List<MemoryLinkEntity>)

    @Query("SELECT * FROM memory_links WHERE fromId = :memoryId OR toId = :memoryId")
    abstract suspend fun linksOf(memoryId: Long): List<MemoryLinkEntity>

    @Query("DELETE FROM memory_links WHERE fromId = :memoryId OR toId = :memoryId")
    protected abstract suspend fun deleteLinksOf(memoryId: Long)

    // ---------- 旧版本 ----------

    @Insert
    protected abstract suspend fun insertVersion(version: MemoryVersionEntity): Long

    @Query("SELECT * FROM memory_versions WHERE memoryId = :memoryId ORDER BY id DESC")
    abstract suspend fun versionsOf(memoryId: Long): List<MemoryVersionEntity>

    @Query(
        "DELETE FROM memory_versions WHERE memoryId = :memoryId AND id NOT IN " +
            "(SELECT id FROM memory_versions WHERE memoryId = :memoryId ORDER BY id DESC LIMIT :keep)",
    )
    protected abstract suspend fun trimVersions(memoryId: Long, keep: Int)

    @Query("DELETE FROM memory_versions WHERE memoryId = :memoryId")
    protected abstract suspend fun deleteVersionsOf(memoryId: Long)

    // ---------- 召回回执 ----------

    @Query("DELETE FROM memory_recall_receipts WHERE memoryId = :memoryId")
    protected abstract suspend fun deleteReceiptsOf(memoryId: Long)

    @Query("DELETE FROM memory_records WHERE id = :id")
    protected abstract suspend fun deleteRecordRow(id: Long)

    // ---------- 按归属对象整批删除 ----------

    @Query(
        "DELETE FROM memory_embeddings WHERE memoryId IN " +
            "(SELECT id FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId)",
    )
    protected abstract suspend fun deleteEmbeddingsOfOwner(scope: Int, ownerId: Long)

    @Query(
        "DELETE FROM memory_sources WHERE memoryId IN " +
            "(SELECT id FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId)",
    )
    protected abstract suspend fun deleteSourcesOfOwner(scope: Int, ownerId: Long)

    @Query(
        "DELETE FROM memory_links WHERE " +
            "fromId IN (SELECT id FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId) " +
            "OR toId IN (SELECT id FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId)",
    )
    protected abstract suspend fun deleteLinksOfOwner(scope: Int, ownerId: Long)

    @Query(
        "DELETE FROM memory_fts WHERE rowid IN " +
            "(SELECT id FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId)",
    )
    protected abstract suspend fun deleteFtsOfOwner(scope: Int, ownerId: Long)

    @Query(
        "DELETE FROM memory_versions WHERE memoryId IN " +
            "(SELECT id FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId)",
    )
    protected abstract suspend fun deleteVersionsOfOwner(scope: Int, ownerId: Long)

    @Query(
        "DELETE FROM memory_recall_receipts WHERE memoryId IN " +
            "(SELECT id FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId)",
    )
    protected abstract suspend fun deleteReceiptsOfOwner(scope: Int, ownerId: Long)

    @Query("DELETE FROM memory_records WHERE ownerScope = :scope AND ownerId = :ownerId")
    protected abstract suspend fun deleteRecordsOfOwner(scope: Int, ownerId: Long)

    @Query("DELETE FROM memory_summaries WHERE ownerScope = :scope AND ownerId = :ownerId")
    protected abstract suspend fun deleteSummariesOfOwner(scope: Int, ownerId: Long)

    @Query(
        "DELETE FROM memory_access_grants WHERE (ownerScope = :scope AND ownerId = :ownerId) " +
            "OR (readerScope = :scope AND readerId = :ownerId)",
    )
    protected abstract suspend fun deleteGrantsOfOwner(scope: Int, ownerId: Long)

    @Query("DELETE FROM memory_watermarks WHERE sourceKey LIKE :pattern")
    protected abstract suspend fun deleteWatermarksByPrefix(pattern: String)

    companion object {
        const val KEEP_VERSIONS = 5
    }
}
