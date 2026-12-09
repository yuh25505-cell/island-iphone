package com.island.phone.ai.memory.retrieve

import com.island.phone.ai.memory.merge.MemoryListCodec
import com.island.phone.data.db.memory.MemoryAccessGrantEntity
import com.island.phone.data.db.memory.MemoryOwnerScope
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemoryVisibility

// 这一轮能读哪些归属对象的记忆
class AllowedOwner(val ownerScope: Int, val ownerId: Long, val reason: String)

// 被拒绝的归属对象和原因（给检索调试页显示「为什么读不到」）
class DeniedOwner(val ownerScope: Int, val ownerId: Long, val reason: String)

class ScopeResolution(val allowed: List<AllowedOwner>, val denied: List<DeniedOwner>) {
    fun hasOwner(ownerScope: Int, ownerId: Long): Boolean =
        allowed.any { it.ownerScope == ownerScope && it.ownerId == ownerId }
}

// 权限过滤的规则（P7-1），只做纯判断，不碰数据库，电脑上也能直接测。
// 依据《权限矩阵》和《记忆系统》：
// · 角色私有：只给这个角色自己，没有任何授权能让别的角色读到
// · 群聊：在这个群的场景里只读这个群自己的记忆，不读成员的私有记忆；群聊记忆要在群以外的场景读，必须有明确授权
// · 关系、用户资料：必须有授权，且授权里写着当前的 App 或场景，还要对得上当前场景涉及的那段关系、那份人设
// · 世界线：只在自己的线里读，不需要授权，也不能靠授权给别的线读
// · 番外小剧场：不存在于任何检索范围（写入时就拒收，这里再挡一道作为保险）
// · 没有授权的，宁可不读。授权里 apps 或 scenes 任一个写了当前的 App 或场景就算匹配，两个都空等于什么都没授权
// 过滤发生在算相似度之前，不是先检索再靠提示词让模型忽略
object MemoryScopeRules {

    // 这些来源类型的记忆永远不参与检索
    val NEVER_RETRIEVE_SOURCE_TYPES: Set<String> = setOf("dream_theater", "skit", "theater")

    fun resolve(scope: MemoryReadScope, grants: List<MemoryAccessGrantEntity>): ScopeResolution {
        val allowed = ArrayList<AllowedOwner>()
        val denied = ArrayList<DeniedOwner>()

        fun allow(ownerScope: Int, ownerId: Long, reason: String) {
            if (allowed.none { it.ownerScope == ownerScope && it.ownerId == ownerId }) {
                allowed.add(AllowedOwner(ownerScope, ownerId, reason))
            }
        }

        val groupId = scope.groupId
        val characterId = scope.characterId
        if (groupId != null) {
            allow(MemoryOwnerScope.GROUP, groupId, "这个群自己的记忆")
        } else if (characterId != null) {
            allow(MemoryOwnerScope.CHARACTER, characterId, "这个角色自己的记忆")
        }
        scope.timelineId?.let { allow(MemoryOwnerScope.TIMELINE, it, "当前世界线自己的记忆") }

        for (g in grants) {
            if (g.readerScope != MemoryOwnerScope.CHARACTER || characterId == null || g.readerId != characterId) {
                denied.add(DeniedOwner(g.ownerScope, g.ownerId, "授权的读取人不是当前角色"))
                continue
            }
            if (groupId != null) {
                denied.add(DeniedOwner(g.ownerScope, g.ownerId, "群聊里只读这个群自己的记忆"))
                continue
            }
            when (g.ownerScope) {
                MemoryOwnerScope.CHARACTER, MemoryOwnerScope.TIMELINE ->
                    denied.add(DeniedOwner(g.ownerScope, g.ownerId, "角色私有和世界线的记忆不能靠授权给别人读"))

                MemoryOwnerScope.GROUP, MemoryOwnerScope.RELATION, MemoryOwnerScope.USER -> {
                    if (!grantCovers(g, scope)) {
                        denied.add(DeniedOwner(g.ownerScope, g.ownerId, "授权里没有当前的 App 或场景"))
                    } else if (g.ownerScope == MemoryOwnerScope.RELATION && scope.relationshipId != g.ownerId) {
                        denied.add(DeniedOwner(g.ownerScope, g.ownerId, "不是当前场景涉及的那段关系"))
                    } else if (g.ownerScope == MemoryOwnerScope.USER && scope.userPersonaId != g.ownerId) {
                        denied.add(DeniedOwner(g.ownerScope, g.ownerId, "不是当前的我的人设"))
                    } else {
                        allow(g.ownerScope, g.ownerId, "用户明确授权给这个角色读")
                    }
                }

                else -> denied.add(DeniedOwner(g.ownerScope, g.ownerId, "不认识的记忆归属"))
            }
        }
        return ScopeResolution(allowed, denied)
    }

    // 授权里写了当前的 App 或当前的场景就算匹配
    fun grantCovers(grant: MemoryAccessGrantEntity, scope: MemoryReadScope): Boolean =
        scope.appId in MemoryListCodec.decode(grant.apps) || scope.sceneId in MemoryListCodec.decode(grant.scenes)

    // 一条记忆能不能读；不能读就返回原因，能读返回空
    fun denyReason(scope: MemoryReadScope, resolution: ScopeResolution, record: MemoryRecordEntity): String? {
        if (record.sourceType in NEVER_RETRIEVE_SOURCE_TYPES) return "番外小剧场不进任何检索"
        if (!resolution.hasOwner(record.ownerScope, record.ownerId)) return "不在这一轮能读的范围里"
        if (record.status !in scope.statuses) return "记忆的状态不在可读范围"
        if (record.visibility == MemoryVisibility.APP_SCOPED && record.sourceApp != scope.appId) {
            return "这条记忆只在它自己的 App 里可读"
        }
        return null
    }

    fun allows(scope: MemoryReadScope, resolution: ScopeResolution, record: MemoryRecordEntity): Boolean =
        denyReason(scope, resolution, record) == null
}
