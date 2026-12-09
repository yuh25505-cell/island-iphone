package com.island.phone.ai.context

import java.util.UUID

// 共用读取的「请求」。所有会让模型生成内容的地方，只填这一张表，不自己去读资料。
// 这里不放任何某个 App 专属的字段：加一个新 App，只是填不同的值，不改这个结构。

// 场景设置（字数、记忆设置、总结自定义补充）归谁：只有角色和群聊两种。
// 类型里压根没有「我的人设」，所以我的人设不可能被当成设置的主人
enum class SettingsOwnerType { CHARACTER, GROUP }

data class SettingsOwner(val type: SettingsOwnerType, val id: Long) {
    companion object {
        fun character(id: Long) = SettingsOwner(SettingsOwnerType.CHARACTER, id)
        fun group(id: Long) = SettingsOwner(SettingsOwnerType.GROUP, id)
    }
}

// 原文范围：最近几条，或者某段时间，或者某段记录编号。不用的项留空。
// 聊天一般填 recentCount；记忆总结这类任务填指定的一段
data class SourceRange(
    val recentCount: Int? = null,
    val startTime: Long? = null,
    val endTime: Long? = null,
    val startRecordId: Long? = null,
    val endRecordId: Long? = null,
)

// 一次读取请求。
// appId、sceneId、taskType 都是文字，对应预设里的场景和任务名。
// 四个「要不要读」默认全关，要读哪块就明确打开，不是每次全读。
// 世界书挂载没有单独的编号字段：挂载本来就按「场景 + 对象」存，读的时候用 sceneId 加
// characterId（多人场景用 participantIds）、userPersonaId 去找。
// 角色、我的人设、群聊三个编号各管各的，不能互相顶替，也不能互相兜底
data class ContextReadRequest(
    val requestId: String = newRequestId(),
    val appId: String,
    val sceneId: String,
    val taskType: String,
    val characterId: Long? = null,
    val userPersonaId: Long? = null,
    val groupId: Long? = null,
    val relationshipId: Long? = null,
    val timelineId: Long? = null,
    val presetId: Long? = null,
    // 字数、记忆设置、总结补充读谁的：群聊读群聊的，否则读这个角色的，都没有就是空，不借别人的
    val settingsOwner: SettingsOwner? = defaultSettingsOwner(groupId, characterId),
    val includeRecentContext: Boolean = false,
    val includeSummaryMemory: Boolean = false,
    val includeVectorMemory: Boolean = false,
    val includeAppData: Boolean = false,
    val memoryQuery: String = "",
    val sourceRange: SourceRange? = null,
    // 这个场景里在场的所有角色和 NPC（群聊成员、相遇多人场景）。单人场景留空，就只算 characterId
    val participantIds: List<Long> = emptyList(),
) {
    companion object {
        fun newRequestId(): String = UUID.randomUUID().toString()

        fun defaultSettingsOwner(groupId: Long?, characterId: Long?): SettingsOwner? =
            groupId?.let { SettingsOwner.group(it) } ?: characterId?.let { SettingsOwner.character(it) }
    }
}
