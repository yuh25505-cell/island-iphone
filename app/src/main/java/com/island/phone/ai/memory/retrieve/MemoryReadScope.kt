package com.island.phone.ai.memory.retrieve

import com.island.phone.ai.context.ContextReadRequest
import com.island.phone.data.db.memory.MemoryStatus

// 这一轮要读记忆的「站位」：在哪个 App、哪个场景、面对谁。
// 角色、我的人设、群聊、关系、世界线各管各的编号，不能互相顶替。
// statuses 是允许读的记忆状态，默认只读「正常」的；待确认、有争议、已被更新的默认不读，
// 检索调试页或用户问起过去时才由调用方明确放宽
data class MemoryReadScope(
    val appId: String,
    val sceneId: String,
    val characterId: Long? = null,
    val userPersonaId: Long? = null,
    val groupId: Long? = null,
    val relationshipId: Long? = null,
    val timelineId: Long? = null,
    val statuses: List<Int> = listOf(MemoryStatus.ACTIVE),
) {
    companion object {
        // 直接从共用读取的请求里取站位
        fun of(request: ContextReadRequest, statuses: List<Int> = listOf(MemoryStatus.ACTIVE)): MemoryReadScope =
            MemoryReadScope(
                appId = request.appId,
                sceneId = request.sceneId,
                characterId = request.characterId,
                userPersonaId = request.userPersonaId,
                groupId = request.groupId,
                relationshipId = request.relationshipId,
                timelineId = request.timelineId,
                statuses = statuses,
            )
    }
}
