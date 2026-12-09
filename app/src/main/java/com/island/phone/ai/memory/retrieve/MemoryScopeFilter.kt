package com.island.phone.ai.memory.retrieve

import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryVisibility

// 权限过滤（P7-1）：检索的第一层。先算出这一轮「能读哪些归属对象」，
// 再只从这些归属对象名下取记忆，算相似度之前就把不该读的全挡掉。
// 规则在 MemoryScopeRules，这里只负责从数据库取授权和记忆
class MemoryScopeFilter(private val db: IslandDatabase) {

    // 能读哪些归属对象，以及被拒绝的原因
    suspend fun resolve(scope: MemoryReadScope): ScopeResolution {
        val characterId = scope.characterId
        // 群聊里不查授权：只读这个群自己的记忆
        val grants = if (scope.groupId == null && characterId != null) {
            db.memoryAuxDao().grantsForReader(MemoryOwnerScope.CHARACTER, characterId)
        } else {
            emptyList()
        }
        return MemoryScopeRules.resolve(scope, grants)
    }

    // 这一轮能读的记忆。只从能读的归属对象名下取，取完再对每条检查一遍
    suspend fun visibleRecords(
        scope: MemoryReadScope,
        resolution: ScopeResolution? = null,
    ): List<MemoryRecordEntity> {
        val resolved = resolution ?: resolve(scope)
        val dao = db.memoryDao()
        val out = ArrayList<MemoryRecordEntity>()
        for (owner in resolved.allowed) {
            out.addAll(dao.recordsOfOwnerByStatus(owner.ownerScope, owner.ownerId, scope.statuses))
        }
        return out.filter { MemoryScopeRules.allows(scope, resolved, it) }
    }

    suspend fun visibleRecordIds(scope: MemoryReadScope, resolution: ScopeResolution? = null): List<Long> =
        visibleRecords(scope, resolution).map { it.id }

    // 这一轮能读的记忆编号（只取编号，不取正文，检索时用）。条件在查询里直接挡掉，不先把全部记忆读出来
    suspend fun readableIds(scope: MemoryReadScope, resolution: ScopeResolution? = null): Set<Long> {
        val resolved = resolution ?: resolve(scope)
        val dao = db.memoryDao()
        val out = HashSet<Long>()
        for (owner in resolved.allowed) {
            out.addAll(
                dao.readableIdsOfOwner(
                    scope = owner.ownerScope,
                    ownerId = owner.ownerId,
                    statuses = scope.statuses,
                    bannedTypes = MemoryScopeRules.NEVER_RETRIEVE_SOURCE_TYPES.toList(),
                    appScoped = MemoryVisibility.APP_SCOPED,
                    appId = scope.appId,
                ),
            )
        }
        return out
    }

    // 某一条记忆这一轮能不能读，不能就返回原因（给检索调试页用）
    suspend fun denyReason(scope: MemoryReadScope, memoryId: Long): String? {
        val record = db.memoryDao().recordById(memoryId) ?: return "找不到这条记忆"
        return MemoryScopeRules.denyReason(scope, resolve(scope), record)
    }
}
