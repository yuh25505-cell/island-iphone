package com.island.phone.ai.context.modules

import com.island.phone.ai.context.ContextBlock
import com.island.phone.ai.context.ContextBlockKind
import com.island.phone.ai.context.ContextReadRequest
import com.island.phone.ai.context.SkipReason

// 角色资料：名字、人设正文、关系设定、NPC 绑定的角色、当前人生阶段。只读这个角色自己的，不借别人的。
class CharacterProfileModule : ContextModule {
    override val kind = ContextBlockKind.CHARACTER

    override suspend fun read(request: ContextReadRequest, env: ContextEnv): List<ContextBlock> {
        val source = "characters"
        if (request.groupId != null) {
            return listOf(skip("群聊成员资料等群聊做好后接上", source, env.now))
        }
        val id = request.characterId ?: return listOf(skip("没有指定角色", source, env.now))
        val c = env.data.character(id)
            ?: return listOf(skip("找不到这个角色", source, env.now, id))
        val parts = ArrayList<String>()
        parts.add("名字：" + c.name)
        if (c.persona.isNotBlank()) parts.add(c.persona.trim())
        if (c.relationship.isNotBlank()) parts.add("关系设定：\n" + c.relationship.trim())
        if (c.isNpc) {
            val roles = env.data.boundRoleNames(id)
            if (roles.isNotEmpty()) parts.add("绑定的角色：" + roles.joinToString("、"))
        }
        if (c.lifeStageSummary.isNotBlank()) parts.add("当前人生阶段：\n" + c.lifeStageSummary.trim())
        return listOf(
            ContextBlock.of(kind, parts.joinToString("\n\n"), source, env.now, ownerCharacterId = id),
        )
    }

    private fun skip(detail: String, source: String, now: Long, owner: Long? = null) =
        ContextBlock.skipped(kind, SkipReason.EMPTY, detail, source, now, ownerCharacterId = owner)
}

// 我的人设：请求里指定了哪个就读哪个；没指定就读正在使用的（人设读人设，不会拿角色顶替）
class UserPersonaModule : ContextModule {
    override val kind = ContextBlockKind.USER_PERSONA

    override suspend fun read(request: ContextReadRequest, env: ContextEnv): List<ContextBlock> {
        val source = "user_personas"
        val p = env.data.persona(request.userPersonaId)
            ?: return listOf(
                ContextBlock.skipped(kind, SkipReason.EMPTY, "没有可用的人设", source, env.now),
            )
        val parts = ArrayList<String>()
        parts.add("名字：" + p.name)
        if (p.body.isNotBlank()) parts.add(p.body.trim())
        return listOf(ContextBlock.of(kind, parts.joinToString("\n\n"), source, env.now))
    }
}
