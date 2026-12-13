package com.island.phone.ai.context.modules

import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.MessageEntity
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.character.PersonaEntity
import com.island.phone.data.db.sticker.findSent

// 读取模块要用到的资料入口。模块只认这个接口，不直接碰数据库，方便测试和以后换来源。
interface ContextData {
    suspend fun character(id: Long): CharacterEntity?

    // NPC 绑定的角色名字
    suspend fun boundRoleNames(npcId: Long): List<String>

    // NPC 绑定的角色编号
    suspend fun boundRoleIds(npcId: Long): List<Long> = emptyList()

    // id 为空就读正在使用的我的人设
    suspend fun persona(id: Long?): PersonaEntity?

    // 这个角色最近的 limit 条消息，旧的在前、新的在后
    suspend fun recentMessages(charId: Long, limit: Int): List<MessageEntity>

    // 这个角色在一段消息编号范围里的消息（含两端），旧的在前、新的在后。记忆总结用
    suspend fun messagesInRange(charId: Long, fromId: Long, toId: Long): List<MessageEntity> = emptyList()

    suspend fun lastMessage(charId: Long): MessageEntity?

    // 聊天里这张表情包的画面内容，没识别过就是空
    suspend fun stickerDescription(filePath: String?, name: String): String = ""
}

class DbContextData(private val db: IslandDatabase) : ContextData {
    override suspend fun character(id: Long): CharacterEntity? = db.characterDao().byId(id)

    override suspend fun boundRoleNames(npcId: Long): List<String> =
        db.characterDao().rolesOf(npcId).map { it.name }

    override suspend fun boundRoleIds(npcId: Long): List<Long> =
        db.characterDao().rolesOf(npcId).map { it.id }

    override suspend fun persona(id: Long?): PersonaEntity? =
        if (id == null) db.personaDao().current() else db.personaDao().byId(id)

    override suspend fun recentMessages(charId: Long, limit: Int): List<MessageEntity> =
        db.messageDao().latestByChar(charId, limit).reversed()

    override suspend fun messagesInRange(charId: Long, fromId: Long, toId: Long): List<MessageEntity> =
        db.messageDao().rangeByChar(charId, fromId, toId, Int.MAX_VALUE)

    override suspend fun lastMessage(charId: Long): MessageEntity? =
        db.messageDao().latestByChar(charId, 1).firstOrNull()

    override suspend fun stickerDescription(filePath: String?, name: String): String =
        db.stickerDao().findSent(filePath, name)?.description.orEmpty()
}
