package com.island.phone.ai.context

import com.island.phone.ai.context.modules.ContextData
import com.island.phone.ai.context.modules.WorldbookSource
import com.island.phone.data.db.MessageEntity
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.character.PersonaEntity
import com.island.phone.data.db.preset.MountOwner
import com.island.phone.data.db.preset.PresetWorldbookSlot
import com.island.phone.data.db.preset.WorldbookMountEntity
import com.island.phone.data.db.worldbook.WorldbookEntity
import com.island.phone.data.db.worldbook.WorldbookEntryEntity
import com.island.phone.data.db.worldbook.WorldbookScope
import com.island.phone.data.db.worldbook.WorldbookTrigger
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

// 群聊、相遇多人场景、NPC 跟随角色的世界书。角色 1、2；NPC 9 同时绑 1 和 2
class WorldbookGroupNpcTest {

    private class Data : ContextData {
        override suspend fun character(id: Long) =
            CharacterEntity(id = id, name = "n$id", isNpc = id == 9L, createdAt = 0, updatedAt = 0)

        override suspend fun boundRoleNames(npcId: Long) = emptyList<String>()
        override suspend fun boundRoleIds(npcId: Long) = if (npcId == 9L) listOf(1L, 2L) else emptyList()
        override suspend fun persona(id: Long?): PersonaEntity? = null
        override suspend fun recentMessages(charId: Long, limit: Int) = emptyList<MessageEntity>()
        override suspend fun lastMessage(charId: Long): MessageEntity? = null
    }

    // 书 10 两个角色都挂（位置不同），书 11 只有角色 1 挂，书 12 只有角色 2 挂，书 13 是 NPC 自己挂的
    private class Source(private val scene: String) : WorldbookSource {
        private fun mount(owner: Long, slot: Int, book: Long) = WorldbookMountEntity(
            scene = scene, ownerType = MountOwner.CHARACTER, ownerId = owner, slot = slot,
            worldbookId = book, enabled = true, sortNo = book.toInt(),
        )

        private val all = listOf(
            mount(1, PresetWorldbookSlot.BEFORE, 10),
            mount(1, PresetWorldbookSlot.BEFORE, 11),
            mount(2, PresetWorldbookSlot.AFTER, 10),
            mount(2, PresetWorldbookSlot.BEFORE, 12),
            mount(9, PresetWorldbookSlot.BEFORE, 13),
        )

        override suspend fun mounts(scene: String, ownerType: Int, ownerId: Long, slot: Int) =
            all.filter { it.scene == scene && it.ownerType == ownerType && it.ownerId == ownerId && it.slot == slot }

        override suspend fun book(id: Long) =
            WorldbookEntity(id = id, name = "书$id", enabled = true, createdAt = 0, updatedAt = 0)

        override suspend fun entries(bookId: Long) = listOf(
            WorldbookEntryEntity(
                worldbookId = bookId, title = "t", body = "书$bookId", enabled = true, sortOrder = 0,
                scope = WorldbookScope.GLOBAL, bindIds = "[]", triggerMode = WorldbookTrigger.ALWAYS,
                keywords = "[]", createdAt = 0, updatedAt = 0, injectOrder = 100,
            ),
        )
    }

    private fun read(vararg present: Long, scene: String = "chat"): ContextReadResult = runBlocking {
        ContextReader(Data(), ContextReaders.modules(zone = { ZoneOffset.UTC }, worldbook = Source(scene)), clock = { 5L })
            .read(
                ContextReadRequest(
                    appId = scene, sceneId = scene, taskType = "group",
                    groupId = 7, participantIds = present.toList(),
                ),
            )
    }

    private fun before(result: ContextReadResult) = result.find(ContextBlockKind.WORLDBOOK_BEFORE)!!.text

    @Test
    fun npcOnlyReadsTheRoleThatIsPresent() {
        assertEquals("书10\n\n书11", before(read(1, 9)))
        assertEquals("书12", before(read(2, 9)))
        assertEquals("书10", read(2, 9).find(ContextBlockKind.WORLDBOOK_AFTER)!!.text)
    }

    @Test
    fun bothRolesPresentReadsEverythingAndTheSharedBookOnce() {
        val r = read(1, 2, 9)
        assertEquals("书10\n\n书11\n\n书12", before(r))
        assertEquals(false, r.find(ContextBlockKind.WORLDBOOK_AFTER)!!.isUsable)
    }

    @Test
    fun meetingWithSeveralPeopleWorksTheSameWay() {
        assertEquals("书10\n\n书11", before(read(1, 9, scene = "meet")))
    }

    @Test
    fun npcWithSeveralRolesAndNonePresentReadsItsOwnBooks() {
        assertEquals("书13", before(read(9)))
    }
}
