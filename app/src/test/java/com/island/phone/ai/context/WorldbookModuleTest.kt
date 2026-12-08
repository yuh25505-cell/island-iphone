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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

// 世界书读取：通用加角色的挂载合并、同一本书只留一份、身份范围、关键词、位置、工具类只读最高、注入数字大的先读
class WorldbookModuleTest {

    private class FakeData : ContextData {
        override suspend fun character(id: Long) =
            CharacterEntity(id = id, name = "阿远", persona = "p", relationship = "r", createdAt = 0, updatedAt = 0)

        override suspend fun boundRoleNames(npcId: Long) = emptyList<String>()
        override suspend fun persona(id: Long?) =
            PersonaEntity(id = 2, name = "小周", body = "b", isCurrent = true, createdAt = 0, updatedAt = 0)

        override suspend fun recentMessages(charId: Long, limit: Int) = emptyList<MessageEntity>()
        override suspend fun lastMessage(charId: Long): MessageEntity? = null
    }

    private fun mount(scene: String, type: Int, owner: Long, slot: Int, book: Long, sort: Int = 0, on: Boolean = true) =
        WorldbookMountEntity(
            scene = scene, ownerType = type, ownerId = owner, slot = slot,
            worldbookId = book, enabled = on, sortNo = sort,
        )

    private fun entry(
        book: Long,
        title: String,
        body: String,
        scope: Int = WorldbookScope.GLOBAL,
        bind: String = "[]",
        trigger: Int = WorldbookTrigger.ALWAYS,
        keywords: String = "[]",
        on: Boolean = true,
        inject: Int = 100,
    ) = WorldbookEntryEntity(
        worldbookId = book, title = title, body = body, enabled = on, sortOrder = 0, scope = scope,
        bindIds = bind, triggerMode = trigger, keywords = keywords, createdAt = 0, updatedAt = 0,
        injectOrder = inject,
    )

    private class FakeSource(
        val mounts: List<WorldbookMountEntity>,
        val books: Map<Long, Boolean>,
        val entries: Map<Long, List<WorldbookEntryEntity>>,
    ) : WorldbookSource {
        override suspend fun mounts(scene: String, ownerType: Int, ownerId: Long, slot: Int) =
            mounts.filter { it.scene == scene && it.ownerType == ownerType && it.ownerId == ownerId && it.slot == slot }
                .sortedBy { it.sortNo }

        override suspend fun book(id: Long) =
            books[id]?.let { WorldbookEntity(id = id, name = "书$id", enabled = it, createdAt = 0, updatedAt = 0) }

        override suspend fun entries(bookId: Long) = entries[bookId].orEmpty()
    }

    private fun read(
        source: WorldbookSource,
        scene: String = "chat",
        task: String = "private",
        char: Long? = 1,
        group: Long? = null,
        query: String = "",
    ): ContextReadResult = runBlocking {
        ContextReader(FakeData(), ContextReaders.modules(zone = { ZoneOffset.UTC }, worldbook = source), clock = { 5L })
            .read(
                ContextReadRequest(
                    appId = scene, sceneId = scene, taskType = task,
                    characterId = char, userPersonaId = 2, groupId = group, memoryQuery = query,
                ),
            )
    }

    @Test
    fun sceneMountAndCharacterMountAreMergedAndTheSameBookIsKeptOnce() {
        val s = FakeSource(
            mounts = listOf(
                mount("chat", MountOwner.SCENE, 0, PresetWorldbookSlot.BEFORE, 10),
                mount("chat", MountOwner.CHARACTER, 1, PresetWorldbookSlot.BEFORE, 10),
                mount("chat", MountOwner.CHARACTER, 1, PresetWorldbookSlot.BEFORE, 11, sort = 1),
            ),
            books = mapOf(10L to true, 11L to true),
            entries = mapOf(
                10L to listOf(entry(10, "a", "甲"), entry(10, "b", "乙")),
                11L to listOf(entry(11, "c", "丙")),
            ),
        )
        val text = read(s).find(ContextBlockKind.WORLDBOOK_BEFORE)!!.text
        assertEquals("甲\n\n乙\n\n丙", text)
    }

    @Test
    fun anotherCharactersMountAndBindingsAreNotRead() {
        val s = FakeSource(
            mounts = listOf(
                mount("chat", MountOwner.CHARACTER, 2, PresetWorldbookSlot.AFTER, 10),
                mount("chat", MountOwner.SCENE, 0, PresetWorldbookSlot.AFTER, 11),
            ),
            books = mapOf(10L to true, 11L to true),
            entries = mapOf(
                10L to listOf(entry(10, "a", "二号自己的书")),
                11L to listOf(
                    entry(11, "b", "全局"),
                    entry(11, "c", "只给一号", WorldbookScope.CHARACTER, "[1]"),
                    entry(11, "d", "只给二号", WorldbookScope.CHARACTER, "[2]"),
                    entry(11, "e", "只给一个群", WorldbookScope.GROUP, "[7]"),
                ),
            ),
        )
        assertEquals("全局\n\n只给一号", read(s).find(ContextBlockKind.WORLDBOOK_AFTER)!!.text)
        assertEquals(
            "全局\n\n只给二号\n\n二号自己的书",
            read(s, char = 2).find(ContextBlockKind.WORLDBOOK_AFTER)!!.text,
        )
    }

    @Test
    fun keywordEntriesOnlyAppearWhenTheKeywordIsHitAndDisabledThingsAreDropped() {
        val s = FakeSource(
            mounts = listOf(
                mount("chat", MountOwner.SCENE, 0, PresetWorldbookSlot.MIDDLE, 10),
                mount("chat", MountOwner.SCENE, 0, PresetWorldbookSlot.MIDDLE, 11, sort = 1, on = false),
                mount("chat", MountOwner.SCENE, 0, PresetWorldbookSlot.MIDDLE, 12, sort = 2),
            ),
            books = mapOf(10L to true, 11L to true, 12L to false),
            entries = mapOf(
                10L to listOf(
                    entry(10, "k", "海边的事", trigger = WorldbookTrigger.KEYWORD, keywords = "[\"海边\"]"),
                    entry(10, "x", "关着的", on = false),
                    entry(10, "y", "常驻"),
                ),
                11L to listOf(entry(11, "z", "挂载关着")),
                12L to listOf(entry(12, "w", "书关着")),
            ),
        )
        assertEquals("常驻", read(s).find(ContextBlockKind.WORLDBOOK_MIDDLE)!!.text)
        assertEquals("海边的事\n\n常驻", read(s, query = "我们去海边吧").find(ContextBlockKind.WORLDBOOK_MIDDLE)!!.text)
    }

    @Test
    fun nothingMountedGivesASkippedBlockNotAnEmptyTitle() {
        val b = read(FakeSource(emptyList(), emptyMap(), emptyMap())).find(ContextBlockKind.WORLDBOOK_HIGHEST)!!
        assertFalse(b.isUsable)
        assertEquals(SkipReason.EMPTY, b.skipReason)
    }

    @Test
    fun biggerInjectNumberIsReadFirstAndTheSameNumberKeepsTheOldOrderAcrossBooks() {
        val s = FakeSource(
            mounts = listOf(
                mount("chat", MountOwner.SCENE, 0, PresetWorldbookSlot.BEFORE, 10),
                mount("chat", MountOwner.SCENE, 0, PresetWorldbookSlot.BEFORE, 11, sort = 1),
            ),
            books = mapOf(10L to true, 11L to true),
            entries = mapOf(
                10L to listOf(entry(10, "a", "小", inject = 10), entry(10, "b", "大甲", inject = 900)),
                11L to listOf(entry(11, "c", "默认"), entry(11, "d", "大乙", inject = 900)),
            ),
        )
        assertEquals("大甲\n\n大乙\n\n默认\n\n小", read(s).find(ContextBlockKind.WORLDBOOK_BEFORE)!!.text)
    }

    @Test
    fun toolScenesOnlyGetTheHighestSlotFromSceneMounts() {
        val s = FakeSource(
            mounts = listOf(
                mount("memory_summary", MountOwner.SCENE, 0, PresetWorldbookSlot.HIGHEST, 10),
                mount("memory_summary", MountOwner.CHARACTER, 1, PresetWorldbookSlot.HIGHEST, 11),
                mount("memory_summary", MountOwner.SCENE, 0, PresetWorldbookSlot.BEFORE, 12),
            ),
            books = mapOf(10L to true, 11L to true, 12L to true),
            entries = mapOf(
                10L to listOf(entry(10, "a", "通用最高")),
                11L to listOf(entry(11, "b", "角色最高")),
                12L to listOf(entry(12, "c", "前")),
            ),
        )
        val r = read(s, scene = "memory_summary", task = "chat_summary")
        assertEquals("通用最高", r.find(ContextBlockKind.WORLDBOOK_HIGHEST)!!.text)
        assertNull(r.find(ContextBlockKind.WORLDBOOK_BEFORE))
        assertNull(r.find(ContextBlockKind.WORLDBOOK_MIDDLE))
        assertNull(r.find(ContextBlockKind.WORLDBOOK_AFTER))
    }
}
